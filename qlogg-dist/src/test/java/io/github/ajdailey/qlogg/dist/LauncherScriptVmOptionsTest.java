package io.github.ajdailey.qlogg.dist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code src/bin/qlogg} reading {@code qlogg.vmoptions} from the installation folder and the
 * per-user settings folder, run under each of {@code /bin/sh}, {@code dash} and {@code bash} found,
 * against a stub {@code runtime/bin/java} that prints {@code LC_ALL} and its arguments.
 */
@EnabledOnOs(OS.LINUX)
class LauncherScriptVmOptionsTest {
  private static final long BOUND_SECONDS = 60;
  private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
  private static final List<String> BUILT_IN =
      List.of(
          "--enable-native-access=ALL-UNNAMED",
          "-XX:MaxRAMPercentage=50",
          "-Xms64m",
          "-XX:GCTimeRatio=1");

  @TempDir Path temp;

  private Path home;
  private Path config;
  private Path stubRan;

  @BeforeEach
  void stub() throws IOException {
    home = Files.createDirectory(temp.resolve("home"));
    Path script =
        Files.copy(
            Path.of("src", "bin", "qlogg"),
            Files.createDirectory(home.resolve("bin")).resolve("qlogg"));
    stubRan = temp.resolve("stub-ran");
    Path java =
        Files.writeString(
            Files.createDirectories(home.resolve("runtime").resolve("bin")).resolve("java"),
            "#!/bin/sh\n: >'"
                + stubRan
                + "'\nprintf 'LC_ALL=%s\\n' \"${LC_ALL-unset}\"\n"
                + "for a do printf 'arg %s\\n' \"$a\"; done\n");
    Files.setPosixFilePermissions(java, PosixFilePermissions.fromString("rwx------"));
    Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwx------"));
    config = Files.createDirectories(temp.resolve("config").resolve("qlogg"));
    mode(config.getParent(), "rwxr-xr-x");
    mode(config, "rwxr-xr-x");
  }

  @Test
  void appendsTheInstallFileThenThePerUserFileBeforeTheJar() throws Exception {
    String odd = "-Dmock=it's \"a\" $HOME `x` \\n  b";
    Files.write(
        home.resolve("qlogg.vmoptions"),
        bytes(BOM, utf8("# heap\r\n\r\n  -Xmx2g\t \r\n" + odd + "\r\n   # note\n-Du=日")));
    Files.writeString(config.resolve("qlogg.vmoptions"), "-Xmx4g\n");
    for (String shell : shells()) {
      Result result = launch(shell, Map.of("XDG_CONFIG_HOME", config.getParent().toString()));
      assertEquals(0, result.status, shell + result.output);
      assertEquals(expected("unset", "-Xmx2g", odd, "-Du=日", "-Xmx4g"), result.output, shell);
    }
  }

  @Test
  void readsThePerUserFileUnderHomeWhenXdgConfigHomeIsUnsetOrRelative() throws Exception {
    Path user = Files.createDirectories(temp.resolve("user").resolve(".config").resolve("qlogg"));
    Files.writeString(user.resolve("qlogg.vmoptions"), "-Xmx4g\n");
    for (String shell : shells()) {
      Result result = launch(shell, Map.of("HOME", temp.resolve("user").toString()));
      assertEquals(expected("unset", "-Xmx4g"), result.output, shell);
      result =
          launch(shell, Map.of("HOME", temp.resolve("user").toString(), "XDG_CONFIG_HOME", "rel"));
      assertEquals(expected("unset", "-Xmx4g"), result.output, shell);
    }
  }

  /** Java loads the code an option names before QLogg checks its settings folder. */
  @Test
  void skipsAPerUserFileOtherAccountsCanChange() throws Exception {
    Path file = Files.writeString(config.resolve("qlogg.vmoptions"), "-javaagent:/mock.jar\n");
    mode(file, "rw-rw-rw-");
    assertSkipped(file);
    mode(file, "rw-r--r--");
    mode(config, "rwxrwxrwx");
    assertSkipped(config);
    mode(config, "rwxr-xr-x");
    mode(config.getParent(), "rwxrwxrwx");
    assertSkipped(config.getParent());
    mode(config.getParent(), "rwxr-xr-x");
    for (String shell : shells()) {
      assertEquals(
          expected("unset", "-javaagent:/mock.jar"),
          launch(shell, Map.of("XDG_CONFIG_HOME", config.getParent().toString())).output,
          shell);
    }
  }

  @Test
  void trustsAGroupOnlyWhenItHasTheUsersName() throws Exception {
    Path file = Files.writeString(config.resolve("qlogg.vmoptions"), "-Xmx4g\n");
    mode(file, "rw-rw-r--");
    PosixFileAttributes attributes = Files.readAttributes(file, PosixFileAttributes.class);
    if (!attributes.group().getName().equals(attributes.owner().getName())) {
      assertSkipped(file);
      return;
    }
    for (String shell : shells()) {
      assertEquals(
          expected("unset", "-Xmx4g"),
          launch(shell, Map.of("XDG_CONFIG_HOME", config.getParent().toString())).output,
          shell);
    }
  }

  /** The file and its folder can be links; the target and its folders count. */
  @Test
  void followsLinksAndChecksWhatTheyPointTo() throws Exception {
    Path shared = Files.createDirectory(temp.resolve("shared"));
    Path own = Files.createDirectory(shared.resolve("own"));
    mode(own, "rwxr-xr-x");
    Path target = Files.writeString(own.resolve("options"), "-Xmx4g\n");
    mode(target, "rw-r--r--");
    Files.createSymbolicLink(config.resolve("qlogg.vmoptions"), target);
    Path links = Files.createDirectory(temp.resolve("links"));
    mode(links, "rwxr-xr-x");
    Files.createSymbolicLink(links.resolve("qlogg"), config);
    Map<String, String> env = Map.of("XDG_CONFIG_HOME", links.toString());
    // Sticky, as /tmp: others cannot rename the user's folder in it.
    for (String mode : List.of("755", "1777")) {
      chmod(mode, shared);
      for (String shell : shells()) {
        assertEquals(expected("unset", "-Xmx4g"), launch(shell, env).output, shell + mode);
      }
    }
    chmod("777", shared);
    assertSkipped(shared);
  }

  /** Regression: only the folders behind a link were checked, not the one that holds it. */
  @Test
  void aLinkInAFolderOthersCanWriteIsNotTrusted() throws Exception {
    Files.writeString(config.resolve("qlogg.vmoptions"), "-Xmx4g\n");
    mode(config.resolve("qlogg.vmoptions"), "rw-r--r--");
    Path open = Files.createDirectory(temp.resolve("open"));
    Files.createSymbolicLink(open.resolve("qlogg"), config);
    mode(open, "rwxrwxrwx");
    Path links = Files.createDirectory(temp.resolve("links"));
    mode(links, "rwxr-xr-x");
    // Relative, and through the open folder's link.
    Files.createSymbolicLink(links.resolve("qlogg"), Path.of("../open/./qlogg"));
    for (Path base : List.of(open, links)) {
      for (String shell : shells()) {
        Result result = launch(shell, Map.of("XDG_CONFIG_HOME", base.toString()));
        List<String> lines = new ArrayList<>();
        String line =
            skipped(base.resolve("qlogg"), "other accounts can write " + open.toRealPath());
        lines.add(line);
        lines.addAll(expected("unset", "-Dqlogg.notice=" + line));
        assertEquals(lines, result.output, shell);
      }
    }
    mode(open, "rwxr-xr-x");
    for (String shell : shells()) {
      assertEquals(
          expected("unset", "-Xmx4g"),
          launch(shell, Map.of("XDG_CONFIG_HOME", links.toString())).output,
          shell);
    }
  }

  @Test
  void aLinkThatEndsInItselfIsNotFollowedForEver() throws Exception {
    Files.createSymbolicLink(config.resolve("qlogg.vmoptions"), Path.of("qlogg.vmoptions"));
    List<String> lines = new ArrayList<>();
    String line = skipped(config, "it has too many links");
    lines.add(line);
    lines.addAll(expected("unset", "-Dqlogg.notice=" + line));
    for (String shell : shells()) {
      Result result = launch(shell, Map.of("XDG_CONFIG_HOME", config.getParent().toString()));
      assertEquals(lines, result.output, shell);
    }
  }

  /** The first window shows the sentence, so it reaches Java as one argument. */
  @Test
  void theNoticeKeepsEveryCharOfThePath() throws Exception {
    Path odd = Files.createDirectory(temp.resolve("it's \"a\" \\n %s $HOME `id` ;x\ny"));
    Path folder = Files.createDirectory(odd.resolve("qlogg"));
    Files.writeString(folder.resolve("qlogg.vmoptions"), "-Xmx4g\n");
    mode(odd, "rwxr-xr-x");
    mode(folder, "rwxrwxrwx");
    Files.writeString(home.resolve("qlogg.vmoptions"), "-Dqlogg.notice=mock\n");
    for (String shell : shells()) {
      Result result =
          launch(shell, Map.of("XDG_CONFIG_HOME", odd.toString(), "vm_notice", "inherited"));
      assertEquals(0, result.status, shell);
      String output = String.join("\n", result.output);
      String line = skipped(folder, "other accounts can write " + folder.toRealPath());
      assertTrue(output.startsWith(line + "\nLC_ALL="), shell + output);
      assertTrue(
          output.contains("\narg -Dqlogg.notice=mock\narg -Dqlogg.notice=" + line + "\narg -jar\n"),
          shell + output);
      assertEquals(
          expected("unset", "-Dqlogg.notice=mock"),
          launch(shell, Map.of("vm_notice", "inherited")).output,
          shell);
    }
  }

  private static String skipped(Path folder, String reason) {
    return "QLogg does not use " + folder.resolve("qlogg.vmoptions") + ": " + reason + ".";
  }

  private void assertSkipped(Path writable) throws Exception {
    List<String> lines = new ArrayList<>();
    String line = skipped(config, "other accounts can write " + writable.toRealPath());
    lines.add(line);
    lines.addAll(expected("unset", "-Dqlogg.notice=" + line));
    for (String shell : shells()) {
      Result result = launch(shell, Map.of("XDG_CONFIG_HOME", config.getParent().toString()));
      assertEquals(0, result.status, shell);
      assertEquals(lines, result.output, shell);
    }
  }

  private static void mode(Path path, String permissions) throws IOException {
    Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(permissions));
  }

  private static void chmod(String mode, Path path) throws Exception {
    assertEquals(0, new ProcessBuilder("chmod", mode, path.toString()).start().waitFor());
  }

  @Test
  void skipsThePerUserFileInAPortableFolder() throws Exception {
    Files.writeString(config.resolve("qlogg.vmoptions"), "-Xmx4g\n");
    Files.writeString(home.resolve("qlogg.vmoptions"), "-Xmx2g\n");
    for (String marker : List.of("portable.txt", "qlogg.conf", "bin/portable.txt")) {
      Path file = Files.writeString(home.resolve(marker), "mock\n");
      for (String shell : shells()) {
        Result result = launch(shell, Map.of("XDG_CONFIG_HOME", config.getParent().toString()));
        assertEquals(expected("unset", "-Xmx2g"), result.output, shell + " " + marker);
      }
      Files.delete(file);
    }
  }

  @Test
  void passesOnlyTheBuiltInsWithoutAFile() throws Exception {
    for (String shell : shells()) {
      Result result = launch(shell, Map.of("XDG_CONFIG_HOME", config.getParent().toString()));
      assertEquals(expected("unset"), result.output, shell);
    }
  }

  @Test
  void countsBytesAndRestoresLcAll() throws Exception {
    // 4096 bytes in 1368 chars; one more byte fails, which a count of chars would accept.
    String wide = "-D" + "日".repeat(1364) + "xx";
    Files.writeString(home.resolve("qlogg.vmoptions"), wide + "\n", StandardCharsets.UTF_8);
    for (String shell : shells()) {
      Result result = launch(shell, Map.of("LC_ALL", "C.UTF-8"));
      assertEquals(expected("C.UTF-8", wide), result.output, shell);
    }
    Files.writeString(home.resolve("qlogg.vmoptions"), wide + "x\n", StandardCharsets.UTF_8);
    for (String shell : shells()) {
      assertFails(shell, Map.of("LC_ALL", "C.UTF-8"), ", line 1: the line is over 4096 bytes.");
    }
  }

  @Test
  void limitsALineTo4096BytesWithoutItsLineBreak() throws Exception {
    String full = "-D" + "x".repeat(4094);
    Files.writeString(home.resolve("qlogg.vmoptions"), "# mock\n" + full + "\r\n");
    for (String shell : shells()) {
      assertEquals(expected("unset", full), launch(shell, Map.of()).output, shell);
    }
    Files.writeString(home.resolve("qlogg.vmoptions"), "-Xmx2g\n" + full + "x\n");
    for (String shell : shells()) {
      assertFails(shell, Map.of(), ", line 2: the line is over 4096 bytes.");
    }
    Files.writeString(home.resolve("qlogg.vmoptions"), "#" + "x".repeat(4096));
    for (String shell : shells()) {
      assertFails(shell, Map.of(), ", line 1: the line is over 4096 bytes.");
    }
  }

  @Test
  void limitsTheFileTo65536Bytes() throws Exception {
    StringBuilder text = new StringBuilder();
    while (text.length() < 65536) {
      text.append("# ").append("x".repeat(97)).append('\n');
    }
    text.setLength(65536 - BOM.length);
    Files.write(home.resolve("qlogg.vmoptions"), bytes(BOM, utf8(text.toString())));
    for (String shell : shells()) {
      assertEquals(expected("unset"), launch(shell, Map.of()).output, shell);
    }
    text.append('\n');
    Files.write(home.resolve("qlogg.vmoptions"), bytes(BOM, utf8(text.toString())));
    for (String shell : shells()) {
      assertFails(shell, Map.of(), ": the file is over 65536 bytes.");
    }
  }

  @Test
  void limitsEachFileTo256Options() throws Exception {
    StringBuilder text = new StringBuilder();
    List<String> options = new ArrayList<>();
    for (int i = 1; i <= 256; i++) {
      text.append("-Dmock").append(i).append('\n');
      options.add("-Dmock" + i);
    }
    Files.writeString(home.resolve("qlogg.vmoptions"), text);
    Files.writeString(config.resolve("qlogg.vmoptions"), text);
    List<String> both = new ArrayList<>(options);
    both.addAll(options);
    Map<String, String> env = Map.of("XDG_CONFIG_HOME", config.getParent().toString());
    for (String shell : shells()) {
      assertEquals(expected("unset", both.toArray(new String[0])), launch(shell, env).output);
    }
    text.append("# a comment is not an option\n-Dmock257\n");
    Files.writeString(config.resolve("qlogg.vmoptions"), text);
    for (String shell : shells()) {
      assertFails(shell, env, ", line 258: the file holds over 256 options.");
    }
  }

  @Test
  void rejectsAFileThatCannotBeRead() throws Exception {
    Files.createDirectory(home.resolve("qlogg.vmoptions"));
    for (String shell : shells()) {
      assertFails(shell, Map.of(), ": the file cannot be read.");
    }
  }

  @Test
  void checksMemoryOptionsAgainstMemTotal() throws Exception {
    long ram = memTotalKib();
    Path file = home.resolve("qlogg.vmoptions");
    Map<String, List<String>> cases = new LinkedHashMap<>();
    cases.put(
        ", line 2: -Xmx8q is not a size: digits with an optional k, m, g or t.",
        List.of("-Xss2m", "-Xmx8q"));
    cases.put(
        ", line 1: -XX:MaxDirectMemorySize=1.5g is not a size: digits with an optional k, m, g"
            + " or t.",
        List.of("-XX:MaxDirectMemorySize=1.5g"));
    cases.put(
        ", line 1: -XX:MaxRAMPercentage=.5 is not a percentage: digits with an optional"
            + " fraction.",
        List.of("-XX:MaxRAMPercentage=.5"));
    cases.put(
        ", line 1: -Xmx131071k is out of range: 128m to " + ram / 1024 + "m.",
        List.of("-Xmx131071k"));
    cases.put(
        ", line 1: -Xmx" + (ram + 1) + "k is out of range: 128m to " + ram / 1024 + "m.",
        List.of("-Xmx" + (ram + 1) + "k"));
    cases.put(
        ", line 1: -Xms"
            + (ram + 1)
            + "k is out of range: at most "
            + ram / 1024
            + "m, the physical memory.",
        List.of("-Xms" + (ram + 1) + "k"));
    cases.put(
        ", line 1: -XX:MaxDirectMemorySize="
            + (ram + 1)
            + "k is out of range: at most "
            + ram / 1024
            + "m, the physical memory.",
        List.of("-XX:MaxDirectMemorySize=" + (ram + 1) + "k"));
    cases.put(
        ", line 1: -XX:InitialRAMPercentage=90.001 is out of range: 1 to 90.",
        List.of("-XX:InitialRAMPercentage=90.001"));
    cases.put(
        ", line 1: -XX:MaxRAMPercentage=0.999 is out of range: 1 to 90.",
        List.of("-XX:MaxRAMPercentage=0.999"));
    cases.put(
        ", line 1: -Xms"
            + (ram / 2 + 1)
            + "k is out of range: at most "
            + ram / 2 / 1024
            + "m, the maximum heap.",
        List.of("-Xms" + (ram / 2 + 1) + "k"));
    cases.put(
        ", line 2: -Xms"
            + (ram / 10 + 1)
            + "k is out of range: at most "
            + ram * 10000 / 100000 / 1024
            + "m, the maximum heap.",
        List.of("-XX:MaxRAMPercentage=10", "-Xms" + (ram / 10 + 1) + "k"));
    cases.put(
        ", line 1: "
            + ("-Xmx" + "9".repeat(100)).substring(0, 80)
            + "... is out of range: 128m to "
            + ram / 1024
            + "m.",
        List.of("-Xmx" + "9".repeat(100)));
    for (Map.Entry<String, List<String>> entry : cases.entrySet()) {
      Files.write(file, entry.getValue());
      for (String shell : shells()) {
        assertFails(shell, Map.of(), entry.getKey());
      }
    }
    Files.write(file, List.of("-Xmx128m", "-Xms0", "-XX:MaxRAMPercentage=90", "-Xms128m"));
    for (String shell : shells()) {
      assertEquals(
          expected("unset", "-Xmx128m", "-Xms0", "-XX:MaxRAMPercentage=90", "-Xms128m"),
          launch(shell, Map.of()).output,
          shell);
    }
  }

  @Test
  void checksTheLastInitialHeapAgainstTheLastMaximumHeapOfBothFiles() throws Exception {
    Map<String, String> env = Map.of("XDG_CONFIG_HOME", config.getParent().toString());
    Files.write(home.resolve("qlogg.vmoptions"), List.of("-Xmx256m", "-Xms300m"));
    Files.write(config.resolve("qlogg.vmoptions"), List.of("-Xmx512m", "-Xms384m"));
    for (String shell : shells()) {
      assertEquals(
          expected("unset", "-Xmx256m", "-Xms300m", "-Xmx512m", "-Xms384m"),
          launch(shell, env).output,
          shell);
    }
    Files.write(config.resolve("qlogg.vmoptions"), List.of("# mock", "-Xms257m"));
    for (String shell : shells()) {
      Result result = launch(shell, env);
      assertEquals(1, result.status, shell + result.output);
      assertEquals(
          List.of(
              "QLogg cannot read "
                  + config.resolve("qlogg.vmoptions")
                  + ", line 2: -Xms257m is out of range: at most 256m, the maximum heap."),
          result.output,
          shell);
    }
  }

  /** MemTotal from /proc/meminfo, in KiB. */
  private static long memTotalKib() throws IOException {
    for (String line : Files.readAllLines(Path.of("/proc/meminfo"))) {
      if (line.startsWith("MemTotal:")) {
        return Long.parseLong(line.replaceAll("[^0-9]", ""));
      }
    }
    throw new IOException("/proc/meminfo holds no MemTotal");
  }

  private void assertFails(String shell, Map<String, String> env, String suffix) throws Exception {
    Files.deleteIfExists(stubRan);
    Result result = launch(shell, env);
    assertEquals(1, result.status, shell + result.output);
    assertTrue(result.output.size() == 1, shell + result.output);
    String line = result.output.get(0);
    assertTrue(line.startsWith("QLogg cannot read "), shell + line);
    assertTrue(line.endsWith(suffix), shell + line + " / " + suffix);
    assertTrue(line.contains("qlogg.vmoptions"), shell + line);
    assertFalse(Files.exists(stubRan), shell + ": java ran");
  }

  private List<String> expected(String locale, String... options) throws IOException {
    List<String> lines = new ArrayList<>();
    lines.add("LC_ALL=" + locale);
    for (String option : BUILT_IN) {
      lines.add("arg " + option);
    }
    for (String option : options) {
      lines.add("arg " + option);
    }
    lines.add("arg -jar");
    lines.add("arg " + home.toRealPath().resolve("lib").resolve("qlogg.jar"));
    lines.add("arg -m");
    lines.add("arg a 'b'");
    return lines;
  }

  /** Runs the script under shell with -m "a 'b'" and env added to a PATH-only environment. */
  private Result launch(String shell, Map<String, String> env) throws Exception {
    List<String> command = new ArrayList<>();
    command.add(shell);
    command.add(home.resolve("bin").resolve("qlogg").toString());
    command.add("-m");
    command.add("a 'b'");
    ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
    builder.environment().clear();
    builder.environment().put("PATH", "/usr/bin:/bin");
    builder.environment().putAll(env);
    File log = File.createTempFile("launch", ".log", temp.toFile());
    Process process = builder.redirectOutput(log).start();
    assertTrue(process.waitFor(BOUND_SECONDS, TimeUnit.SECONDS), command.toString());
    List<String> lines = Files.readAllLines(log.toPath(), StandardCharsets.UTF_8);
    return new Result(process.exitValue(), lines);
  }

  /** The shells to run the script under: /bin/sh and each of dash and bash installed. */
  private static List<String> shells() {
    List<String> shells = new ArrayList<>();
    for (String shell : List.of("/bin/sh", "/bin/dash", "/bin/bash")) {
      if (Files.isExecutable(Path.of(shell))) {
        shells.add(shell);
      }
    }
    return shells;
  }

  private static byte[] utf8(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  private static byte[] bytes(byte[]... parts) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (byte[] part : parts) {
      out.writeBytes(part);
    }
    return out.toByteArray();
  }

  private record Result(int status, List<String> output) {}
}
