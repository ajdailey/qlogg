package io.github.ajdailey.qlogg.dist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code src/windows/launcher/vmoptions.c}, the {@code qlogg.vmoptions} parser of {@code
 * qlogg.exe}, compiled for the build host with {@code cc} and {@code src/test/c/vmoptions_probe.c}
 * under AddressSanitizer and UndefinedBehaviorSanitizer, and run on generated files.
 */
@EnabledOnOs({OS.LINUX, OS.MAC})
class VmOptionsTest {
  private static final long BOUND_SECONDS = 60;
  private static final int OK = 0;
  private static final int TOO_LARGE = 1;
  private static final int LINE_TOO_LONG = 2;
  private static final int NOT_UTF8 = 3;
  private static final int TOO_MANY = 4;
  private static final int BAD_VALUE = 5;
  private static final int OUT_OF_RANGE = 6;
  private static final long RAM_KIB = 16L * 1024 * 1024;
  private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

  @TempDir static Path build;

  @TempDir Path temp;

  private static Path probe;

  @BeforeAll
  static void compile() throws Exception {
    probe = build.resolve("vmoptions_probe");
    List<String> command = new ArrayList<>();
    command.add("cc");
    command.add("-std=c11");
    command.add("-Wall");
    command.add("-Wextra");
    command.add("-Werror");
    command.add("-g");
    command.add("-fsanitize=address,undefined");
    command.add("-fno-sanitize-recover=all");
    command.add("-I");
    command.add(Path.of("src", "windows", "launcher").toString());
    command.add(Path.of("src", "windows", "launcher", "vmoptions.c").toString());
    command.add(Path.of("src", "test", "c", "vmoptions_probe.c").toString());
    command.add("-o");
    command.add(probe.toString());
    assertEquals("", run(command, 0));
  }

  @Test
  void takesEachLineAsOneOptionInOrder() throws Exception {
    String text =
        "# heap\r\n\r\n  -Xmx8g  \r\n\t-Dqlogg.mock=a  b\r\n   # indented comment\n"
            + "\"-Dquoted=x y\"\n-Dpath=%TEMP%\\mock\n-XX:+UseG1GC";
    assertEquals(
        List.of(
            "status " + OK + " line 0",
            option(3, "-Xmx8g"),
            option(4, "-Dqlogg.mock=a  b"),
            option(6, "\"-Dquoted=x y\""),
            option(7, "-Dpath=%TEMP%\\mock"),
            option(8, "-XX:+UseG1GC")),
        parse(bytes(BOM, utf8(text))));
  }

  @Test
  void decodesUtf8ToUtf16() throws Exception {
    String value = "-Dname=café 日本 😀";
    assertEquals(List.of("status " + OK + " line 0", option(1, value)), parse(utf8(value + "\n")));
  }

  @Test
  void readsAnEmptyFileOrABomAsNoOptions() throws Exception {
    assertEquals(List.of("status " + OK + " line 0"), parse(new byte[0]));
    assertEquals(List.of("status " + OK + " line 0"), parse(BOM));
    assertEquals(List.of("status " + OK + " line 0"), parse(utf8("\n \r\n# only\n")));
  }

  @Test
  void limitsALineTo4096BytesWithoutItsLineBreak() throws Exception {
    String full = "-D" + "x".repeat(4094);
    assertEquals(
        List.of("status " + OK + " line 0", option(2, full)),
        parse(utf8("# mock\n" + full + "\r\n")));
    assertEquals(
        List.of("status " + LINE_TOO_LONG + " line 2"), parse(utf8("-Xmx8g\n" + full + "x\n")));
    assertEquals(
        List.of("status " + LINE_TOO_LONG + " line 1"), parse(utf8("#" + "x".repeat(4096))));
    // Spaces count: the limit applies before trimming.
    assertEquals(List.of("status " + LINE_TOO_LONG + " line 1"), parse(utf8(" " + full + "\n")));
  }

  @Test
  void limitsTheFileTo65536Bytes() throws Exception {
    StringBuilder text = new StringBuilder();
    while (text.length() < 65536) {
      text.append("# ").append("x".repeat(97)).append('\n');
    }
    text.setLength(65536);
    assertEquals(List.of("status " + OK + " line 0"), parse(utf8(text.toString())));
    text.setLength(65535);
    text.append("\n\n");
    assertEquals(List.of("status " + TOO_LARGE + " line 0"), parse(utf8(text.toString())));
  }

  @Test
  void limitsTheFileTo256Options() throws Exception {
    StringBuilder text = new StringBuilder();
    List<String> expected = new ArrayList<>();
    expected.add("status " + OK + " line 0");
    for (int i = 1; i <= 256; i++) {
      text.append("-Dmock").append(i).append('\n');
      expected.add(option(i, "-Dmock" + i));
    }
    assertEquals(expected, parse(utf8(text.toString())));
    text.append("# a comment is not an option\n-Dmock257\n");
    assertEquals(List.of("status " + TOO_MANY + " line 258"), parse(utf8(text.toString())));
  }

  @Test
  void rejectsBytesThatAreNotUtf8() throws Exception {
    byte[][] bad = {
      {(byte) 0x80},
      {(byte) 0xC0, (byte) 0xAF},
      {(byte) 0xE0, (byte) 0x80, (byte) 0xAF},
      {(byte) 0xED, (byte) 0xA0, (byte) 0x80},
      {(byte) 0xF4, (byte) 0x90, (byte) 0x80, (byte) 0x80},
      {(byte) 0xF8, (byte) 0x88, (byte) 0x80, (byte) 0x80, (byte) 0x80},
      {(byte) 0xE6, (byte) 0x97},
      {(byte) 0xE6, (byte) 0x97, 'x'},
      {0},
    };
    for (byte[] sequence : bad) {
      byte[] option = bytes(utf8("-Xmx8g\n-Dmock="), sequence, utf8("\n-Xss2m\n"));
      assertEquals(List.of("status " + NOT_UTF8 + " line 2"), parse(option), hex(sequence));
      byte[] comment = bytes(utf8("-Xmx8g\n# "), sequence, utf8("\n"));
      assertEquals(List.of("status " + NOT_UTF8 + " line 2"), parse(comment), hex(sequence));
    }
  }

  @Test
  void acceptsMemoryOptionsWithinTheirBounds() throws Exception {
    String text =
        "-Xmx128m\n-Xmx8G\n-Xms0\n-Xms8388608k\n-XX:MaxDirectMemorySize=16g\n"
            + "-XX:MaxRAMPercentage=1\n-XX:MaxRAMPercentage=90.000\n"
            + "-XX:InitialRAMPercentage=0012.5\n";
    assertEquals("status " + OK + " line 0", check(text, RAM_KIB).get(0));
    // Without the physical memory only the other bounds apply.
    assertEquals("status " + OK + " line 0", check("-Xmx16t\n-Xms8t\n", 0).get(0));
  }

  @Test
  void refusesASizeThatIsNotDigitsAndOneSuffix() throws Exception {
    for (String value : List.of("", "8q", "8gb", "k", "-1g", "8 g", "1.5g", "0x10m")) {
      for (String option : List.of("-Xmx", "-Xms", "-XX:MaxDirectMemorySize=")) {
        assertEquals(
            List.of(
                "status " + BAD_VALUE + " line 2",
                option + value + " is not a size: digits with an optional k, m, g or t"),
            check("-Xss2m\n" + option + value + "\n", RAM_KIB));
      }
    }
  }

  @Test
  void refusesAPercentageThatIsNotDigitsAndAFraction() throws Exception {
    for (String value : List.of("", "50%", ".5", "5.", "5.5.5", "1e1", "-5")) {
      String option = "-XX:MaxRAMPercentage=" + value;
      assertEquals(
          List.of(
              "status " + BAD_VALUE + " line 1",
              option + " is not a percentage: digits with an optional fraction"),
          check(option + "\n", RAM_KIB));
    }
  }

  @Test
  void boundsTheMaximumHeap() throws Exception {
    assertEquals(
        List.of(
            "status " + OUT_OF_RANGE + " line 1", "-Xmx131071k is out of range: 128m to 16384m"),
        check("-Xmx131071k\n", RAM_KIB));
    assertEquals(
        List.of("status " + OUT_OF_RANGE + " line 1", "-Xmx16385m is out of range: 128m to 16384m"),
        check("-Xmx16385m\n", RAM_KIB));
    assertEquals(
        List.of("status " + OUT_OF_RANGE + " line 1", "-Xmx127m is out of range: at least 128m"),
        check("-Xmx127m\n", 0));
    assertEquals(
        List.of(
            "status " + OUT_OF_RANGE + " line 1",
            "-Xmx99999999999999999999999t is out of range: 128m to 16384m"),
        check("-Xmx99999999999999999999999t\n", RAM_KIB));
    // A byte count rounds up to KiB.
    assertEquals(
        List.of(
            "status " + OUT_OF_RANGE + " line 1",
            "-Xmx17179869185 is out of range: 128m to 16384m"),
        check("-Xmx17179869185\n", RAM_KIB));
  }

  @Test
  void boundsTheInitialHeapByMemoryAndTheMaximumHeap() throws Exception {
    assertEquals(
        List.of(
            "status " + OUT_OF_RANGE + " line 1",
            "-Xms17g is out of range: at most 16384m, the physical memory"),
        check("-Xms17g\n-Xmx16g\n", RAM_KIB));
    assertEquals(
        List.of(
            "status " + OUT_OF_RANGE + " line 2",
            "-Xms3g is out of range: at most 2048m, the maximum heap"),
        check("-Xmx2g\n-Xms3g\n", RAM_KIB));
    // The last -Xmx and the last -Xms count.
    assertEquals(
        List.of(
            "status " + OUT_OF_RANGE + " line 4",
            "-Xms2049m is out of range: at most 2048m, the maximum heap"),
        check("-Xms4g\n-Xmx8g\n-Xmx2g\n-Xms2049m\n", RAM_KIB));
    assertEquals("status " + OK + " line 0", check("-Xms4g\n-Xmx2g\n-Xms1g\n", RAM_KIB).get(0));
    // Without -Xmx: the built-in 50%, else the last -XX:MaxRAMPercentage=.
    assertEquals(
        List.of(
            "status " + OUT_OF_RANGE + " line 1",
            "-Xms8193m is out of range: at most 8192m, the maximum heap"),
        check("-Xms8193m\n", RAM_KIB));
    assertEquals("status " + OK + " line 0", check("-Xms8g\n", RAM_KIB).get(0));
    assertEquals(
        List.of(
            "status " + OUT_OF_RANGE + " line 2",
            "-Xms2g is out of range: at most 1638m, the maximum heap"),
        check("-XX:MaxRAMPercentage=10\n-Xms2g\n", RAM_KIB));
    assertEquals(
        "status " + OK + " line 0", check("-XX:MaxRAMPercentage=75\n-Xms12g\n", RAM_KIB).get(0));
    // Without the physical memory and -Xmx, -Xms has no upper bound.
    assertEquals("status " + OK + " line 0", check("-Xms64t\n", 0).get(0));
  }

  @Test
  void boundsDirectMemoryAndThePercentages() throws Exception {
    assertEquals(
        List.of(
            "status " + OUT_OF_RANGE + " line 1",
            "-XX:MaxDirectMemorySize=16385m is out of range: at most 16384m, the physical memory"),
        check("-XX:MaxDirectMemorySize=16385m\n", RAM_KIB));
    for (String option : List.of("-XX:MaxRAMPercentage=", "-XX:InitialRAMPercentage=")) {
      for (String value : List.of("0", "0.999", "90.001", "91", "100", "99999999999")) {
        assertEquals(
            List.of(
                "status " + OUT_OF_RANGE + " line 1", option + value + " is out of range: 1 to 90"),
            check(option + value + "\n", RAM_KIB));
      }
    }
  }

  @Test
  void showsALongOptionCutTo80Chars() throws Exception {
    String option = "-Xmx" + "9".repeat(100);
    assertEquals(
        List.of(
            "status " + OUT_OF_RANGE + " line 1",
            option.substring(0, 80) + "... is out of range: 128m to 16384m"),
        check(option + "\n", RAM_KIB));
    assertEquals(
        List.of(
            "status " + BAD_VALUE + " line 1",
            "-Xmx? is not a size: digits with an optional k, m, g or t"),
        check("-Xmx\u65e5\n", RAM_KIB));
  }

  private List<String> check(String text, long ramKib) throws Exception {
    return parse(utf8(text), Long.toString(ramKib));
  }

  private List<String> parse(byte[] content) throws Exception {
    return parse(content, null);
  }

  private List<String> parse(byte[] content, String ramKib) throws Exception {
    Path file = Files.write(temp.resolve("qlogg.vmoptions"), content);
    List<String> command = new ArrayList<>();
    command.add(probe.toString());
    command.add(file.toString());
    if (ramKib != null) {
      command.add(ramKib);
    }
    List<String> lines = new ArrayList<>();
    for (String line : run(command, 0).split("\n", -1)) {
      if (!line.isEmpty()) {
        lines.add(line);
      }
    }
    return lines;
  }

  /** Runs command, asserts its exit status and returns its standard output and error. */
  private static String run(List<String> command, int status)
      throws IOException, InterruptedException {
    File log = File.createTempFile("vmoptions", ".log", build.toFile());
    Process process =
        new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log).start();
    assertTrue(process.waitFor(BOUND_SECONDS, TimeUnit.SECONDS), command.toString());
    String output = Files.readString(log.toPath(), StandardCharsets.UTF_8);
    assertEquals(status, process.exitValue(), output);
    return output;
  }

  private static String option(int line, String value) {
    StringBuilder text = new StringBuilder().append(line);
    for (int i = 0; i < value.length(); i++) {
      text.append(String.format(" %04x", (int) value.charAt(i)));
    }
    return text.toString();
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

  private static String hex(byte[] sequence) {
    StringBuilder text = new StringBuilder();
    for (byte b : sequence) {
      text.append(String.format("%02x ", b & 0xFF));
    }
    return text.toString().trim();
  }
}
