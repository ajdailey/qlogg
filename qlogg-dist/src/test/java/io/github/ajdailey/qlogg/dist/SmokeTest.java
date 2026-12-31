package io.github.ajdailey.qlogg.dist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.app.controller.EncodingChoices;
import io.github.ajdailey.qlogg.core.testkit.TempTrees;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Runs the packaged artifacts as a user would. Needs a display; the window assertions need X11
 * (Xvfb). Each launch uses its own settings directory, so natives are cached inside it.
 */
@Tag("swt")
class SmokeTest {
  private static final long BOUND_SECONDS = ChildRun.BOUND_SECONDS;
  private static final Pattern OPENED =
      Pattern.compile("Main window open: client area (\\d+)x(\\d+), location (-?\\d+),(-?\\d+)");

  @TempDir Path temp;

  private static Path jar() {
    return Path.of(System.getProperty("qlogg.jar"));
  }

  private static String java() {
    return Path.of(System.getProperty("java.home"), "bin", "java").toString();
  }

  private static List<String> windowArgs(Path settings, Path log) {
    List<String> args = new ArrayList<String>();
    args.add("-m");
    args.add("-d");
    args.add("1");
    args.add("--settings");
    args.add(settings.toString());
    args.add("--window-width");
    args.add("900");
    args.add("--window-height");
    args.add("600");
    args.add("--window-x");
    args.add("50");
    args.add("--window-y");
    args.add("40");
    args.add(log.toString());
    return args;
  }

  private static void assertOpened(ChildRun run) throws InterruptedException {
    Matcher m = run.await(OPENED);
    assertNotNull(m, "no window line: " + run.describe());
    assertEquals("900", m.group(1), run.describe());
    assertEquals("600", m.group(2), run.describe());
    // GTK 4 has no API to move a toplevel window; the shell reads 0,0 there.
    if (!"1".equals(System.getenv("SWT_GTK4"))) {
      assertEquals("50", m.group(3), run.describe());
      assertEquals("40", m.group(4), run.describe());
    }
  }

  @Test
  void versionComesFromTheManifest() throws Exception {
    List<String> command = List.of(java(), "-jar", jar().toString(), "-v");
    try (ChildRun run = new ChildRun(command, Map.of(), false)) {
      assertNotNull(run.await(Pattern.compile("^qlogg ")), run.describe());
      // First line: LogManager prints an error first when it cannot load RetainingLogManager.
      assertEquals("qlogg " + System.getProperty("qlogg.version"), run.seen.get(0), run.describe());
      assertTrue(run.process.waitFor(BOUND_SECONDS, TimeUnit.SECONDS), run.describe());
      assertEquals(0, run.process.exitValue(), run.describe());
    }
  }

  /** {@code qlogg.exe}'s start, over a copy of the jar in a folder with a CJK name. */
  @Test
  void urlClassLoaderStartRunsTheJar() throws Exception {
    Path folder;
    try {
      folder = temp.resolve("日本");
    } catch (InvalidPathException e) {
      assumeTrue(false, "file names cannot hold CJK under sun.jnu.encoding here");
      return;
    }
    Path copy = Files.createDirectories(folder.resolve("lib")).resolve("qlogg.jar");
    Files.copy(jar(), copy);
    Path classes =
        Path.of(ExeLoaderProbe.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    List<String> command =
        List.of(java(), "-cp", classes.toString(), ExeLoaderProbe.class.getName(), "-v");
    try (ChildRun run = new ChildRun(command, Map.of("QLOGG_PROBE_JAR", copy.toString()), false)) {
      assertNotNull(run.await(Pattern.compile("^qlogg ")), run.describe());
      assertEquals("qlogg " + System.getProperty("qlogg.version"), run.seen.get(0), run.describe());
      assertTrue(run.process.waitFor(BOUND_SECONDS, TimeUnit.SECONDS), run.describe());
      assertEquals(0, run.process.exitValue(), run.describe());
    }
  }

  /** A Windows build wrote CRLF digests and listed natives in case-insensitive order. */
  @Test
  void jarContentDoesNotDependOnTheBuildHost() throws Exception {
    int digests = 0;
    int lists = 0;
    try (ZipFile zip = new ZipFile(jar().toFile())) {
      Enumeration<? extends ZipEntry> entries = zip.entries();
      while (entries.hasMoreElements()) {
        ZipEntry entry = entries.nextElement();
        if (entry.getName().endsWith(".sha256")) {
          digests++;
          try (InputStream in = zip.getInputStream(entry)) {
            String text = new String(in.readAllBytes(), StandardCharsets.US_ASCII);
            assertFalse(text.contains("\r"), entry.getName());
          }
        }
      }
      Properties index = new Properties();
      try (InputStream in = zip.getInputStream(zip.getEntry("META-INF/qlogg/index.properties"))) {
        index.load(in);
      }
      for (String key : index.stringPropertyNames()) {
        if (key.startsWith("natives.")) {
          lists++;
          List<String> names = List.of(index.getProperty(key).split(","));
          List<String> sorted = new ArrayList<String>(names);
          Collections.sort(sorted);
          assertEquals(sorted, names, key);
        }
      }
    }
    assertTrue(digests > 0);
    assertEquals(6, lists);
  }

  /** The jar copied alone carries QLogg's license and the third-party notices. */
  @Test
  void jarCarriesTheNotices() throws Exception {
    try (ZipFile zip = new ZipFile(jar().toFile())) {
      for (String name : List.of("LICENSE", "NOTICE", "THIRD-PARTY.txt")) {
        ZipEntry entry = zip.getEntry("META-INF/" + name);
        assertNotNull(entry, name);
        assertTrue(entry.getSize() > 0, name);
      }
      try (InputStream in = zip.getInputStream(zip.getEntry("META-INF/THIRD-PARTY.txt"))) {
        String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(text.contains("Eclipse Temurin"), text);
      }
    }
  }

  @Test
  void universalJarOpensTheWindow() throws Exception {
    Path log = Files.writeString(temp.resolve("app.log"), "mock line\n");
    List<String> command = new ArrayList<String>();
    command.add(java());
    command.add("-jar");
    command.add(jar().toString());
    command.addAll(windowArgs(temp.resolve("settings"), log));
    Path cache = temp.resolve("cache");
    Map<String, String> env =
        Map.of("XDG_CACHE_HOME", cache.toString(), "LOCALAPPDATA", cache.toString());
    try (ChildRun run = new ChildRun(command, env, false)) {
      assertOpened(run);
    }
    Path settings = temp.resolve("settings");
    assertFalse(Files.exists(settings.resolve("cache").resolve("swt")), "natives in the settings");
    assertFalse(Files.exists(settings.resolve("logs")), "a run without -l wrote a logs folder");
    TempTrees.delete(settings, Duration.ofSeconds(BOUND_SECONDS));
    if (Files.exists(cache)) {
      TempTrees.delete(cache, Duration.ofSeconds(BOUND_SECONDS));
    }
  }

  /** Unpacks the linux-x86_64 bundle and returns its {@code qlogg} directory. */
  private Path unpackLinuxBundle() throws Exception {
    String target = System.getProperty("qlogg.target.name");
    assumeTrue("linux-x86_64".equals(target), "the host bundle is " + target);
    assumeFalse(Boolean.getBoolean("qlogg.archives.skip"), "-Dqlogg.archives.skip=true");
    Path archive =
        Path.of(System.getProperty("qlogg.dist.dir"))
            .resolve(
                "qlogg-" + System.getProperty("qlogg.version") + "-linux-x86_64-portable.tar.gz");
    assertTrue(Files.isRegularFile(archive), archive.toString());
    Path unpacked = Files.createDirectory(temp.resolve("unpacked"));
    Process tar =
        new ProcessBuilder("tar", "-xzf", archive.toString(), "-C", unpacked.toString())
            .inheritIO()
            .start();
    assertTrue(tar.waitFor(BOUND_SECONDS, TimeUnit.SECONDS));
    assertEquals(0, tar.exitValue());
    return unpacked.resolve("qlogg");
  }

  /** The jar alone unpacks its natives to the per-user cache, never into the settings folder. */
  @Test
  void theJarAloneUnpacksToThePerUserCache() throws Exception {
    Path alone = Files.copy(jar(), Files.createDirectory(temp.resolve("alone")).resolve("q.jar"));
    Path settings = Files.createDirectory(temp.resolve("settings"));
    Path cache = temp.resolve("xdg");
    assertPrintsTheVersion(alone, settings, cache);
    assertFalse(Files.exists(settings.resolve("cache")), "natives in the settings folder");
    if (System.getProperty("qlogg.target.name").startsWith("linux")) {
      assertTrue(Files.isDirectory(cache.resolve("qlogg").resolve("swt")));
    }
  }

  /**
   * The universal zip runs from its own natives. The per-user cache is a file here, so a start that
   * unpacks fails. Only a linux-x86_64 host builds the archives; CI's bundle check runs the zip on
   * each target.
   */
  @Test
  void theUniversalZipUnpacksNothing() throws Exception {
    String host = System.getProperty("qlogg.target.name");
    assumeTrue("linux-x86_64".equals(host), "no archives on " + host);
    assumeFalse(Boolean.getBoolean("qlogg.archives.skip"), "-Dqlogg.archives.skip=true");
    Path archive =
        Path.of(System.getProperty("qlogg.dist.dir"))
            .resolve("qlogg-" + System.getProperty("qlogg.version") + ".zip");
    assertTrue(Files.isRegularFile(archive), archive.toString());
    Path unpacked = Files.createDirectory(temp.resolve("universal"));
    try (ZipFile zip = new ZipFile(archive.toFile())) {
      Enumeration<? extends ZipEntry> entries = zip.entries();
      while (entries.hasMoreElements()) {
        ZipEntry entry = entries.nextElement();
        Path file = unpacked.resolve(entry.getName()).normalize();
        assertTrue(file.startsWith(unpacked), entry.getName());
        if (entry.isDirectory()) {
          Files.createDirectories(file);
        } else {
          Files.createDirectories(file.getParent());
          try (InputStream in = zip.getInputStream(entry)) {
            Files.copy(in, file);
          }
        }
      }
    }
    Path lib = unpacked.resolve("qlogg").resolve("lib");
    for (String target :
        List.of(
            "linux-x86_64",
            "linux-aarch64",
            "windows-x86_64",
            "windows-aarch64",
            "macos-x86_64",
            "macos-aarch64")) {
      assertTrue(Files.isRegularFile(lib.resolve("swt").resolve(target).resolve("about.html")));
    }
    Path settings = Files.createDirectory(temp.resolve("settings"));
    Path blocked = Files.createFile(temp.resolve("blocked"));
    assertPrintsTheVersion(lib.resolve("qlogg.jar"), settings, blocked);
    assertFalse(Files.exists(settings.resolve("cache")), "natives in the settings folder");
  }

  /** Runs {@code -v}, which prepares the natives first, with a settings folder and a cache. */
  private static void assertPrintsTheVersion(Path jar, Path settings, Path cache) throws Exception {
    List<String> command =
        List.of(java(), "-jar", jar.toString(), "--settings", settings.toString(), "-v");
    Map<String, String> env =
        Map.of("XDG_CACHE_HOME", cache.toString(), "LOCALAPPDATA", cache.toString());
    try (ChildRun run = new ChildRun(command, env, false)) {
      assertNotNull(run.await(Pattern.compile("^qlogg ")), run.describe());
      assertTrue(run.process.waitFor(BOUND_SECONDS, TimeUnit.SECONDS), run.describe());
      assertEquals(0, run.process.exitValue(), run.describe());
    }
  }

  @Test
  void linuxBundleCarriesThePortableMarker() throws Exception {
    Path home = unpackLinuxBundle();
    assertEquals(1, Files.readAllLines(home.resolve("portable.txt")).size());
    assertFalse(Files.exists(home.resolve("qlogg.conf")), "the archive holds qlogg.conf");
  }

  @Test
  void linuxBundleRunsWithoutASystemJava() throws Exception {
    Path home = unpackLinuxBundle();
    // PATH holds only what bin/qlogg runs besides java, and bwrap, through which gdk-pixbuf loads
    // images on newer systems: GTK aborts when it cannot load an icon.
    Path bin = Files.createDirectory(temp.resolve("path"));
    Files.createSymbolicLink(bin.resolve("uname"), Path.of("/usr/bin/uname"));
    Files.createSymbolicLink(bin.resolve("readlink"), Path.of("/usr/bin/readlink"));
    Files.createSymbolicLink(bin.resolve("mkdir"), Path.of("/usr/bin/mkdir"));
    Path sandbox = Path.of("/usr/bin/bwrap");
    if (Files.exists(sandbox)) {
      Files.createSymbolicLink(bin.resolve("bwrap"), sandbox);
    }
    List<String> command = new ArrayList<String>();
    command.add(home.resolve("bin").resolve("qlogg").toString());
    Path log = Files.writeString(temp.resolve("bundle.log"), "mock line\n");
    command.add("-l");
    command.addAll(windowArgs(temp.resolve("bundle-settings"), log));
    Map<String, String> env = new HashMap<String, String>();
    env.put("PATH", bin.toString());
    env.put("GDK_BACKEND", "x11");
    env.put("HOME", temp.toString());
    for (String name : List.of("DISPLAY", "XAUTHORITY")) {
      String value = System.getenv(name);
      if (value != null) {
        env.put(name, value);
      }
    }
    try (ChildRun run = new ChildRun(command, env, true)) {
      Matcher java = run.await(Pattern.compile("on Java (\\S+) from (\\S+)"));
      assertNotNull(java, run.describe());
      assertEquals(home.resolve("runtime").toRealPath().toString(), java.group(2), run.describe());
      assertOpened(run);
    }
    assertOnlyTheLogFile(temp.resolve("bundle-settings").resolve("logs"));
  }

  /**
   * The bundle's {@code bin/qlogg}, run against a stub {@code runtime/bin/java} that prints {@code
   * SWT_GTK4} and its arguments: {@code --gtk4} before {@code --} sets {@code SWT_GTK4=1} and is
   * not passed on; one after {@code --} is a file name.
   */
  @Test
  void linuxLauncherGtk4OptionSetsTheEnvironment() throws Exception {
    Path bundle = unpackLinuxBundle();
    Path home = Files.createDirectory(temp.resolve("stub"));
    Path launcher =
        Files.copy(
            bundle.resolve("bin").resolve("qlogg"),
            Files.createDirectory(home.resolve("bin")).resolve("qlogg"));
    Path java =
        Files.writeString(
            Files.createDirectories(home.resolve("runtime").resolve("bin")).resolve("java"),
            "#!/bin/sh\necho \"SWT_GTK4=${SWT_GTK4:-}\"\nfor a do echo \"arg $a\"; done\n");
    Files.setPosixFilePermissions(java, PosixFilePermissions.fromString("rwx------"));
    Files.setPosixFilePermissions(launcher, PosixFilePermissions.fromString("rwx------"));
    List<String> command = List.of(launcher.toString(), "-m", "--gtk4", "--", "--gtk4");
    try (ChildRun run = new ChildRun(command, Map.of("PATH", "/usr/bin:/bin"), true)) {
      assertTrue(run.awaitEnd(), run.describe());
      assertTrue(run.process.waitFor(BOUND_SECONDS, TimeUnit.SECONDS), run.describe());
      assertEquals(
          List.of(
              "SWT_GTK4=1",
              "arg --enable-native-access=ALL-UNNAMED",
              "arg -XX:MaxRAMPercentage=50",
              "arg -Xms64m",
              "arg -XX:GCTimeRatio=1",
              "arg -jar",
              "arg " + home.toRealPath().resolve("lib").resolve("qlogg.jar"),
              "arg -m",
              "arg --",
              "arg --gtk4"),
          run.seen,
          run.describe());
    }
  }

  /**
   * With {@code -l} and {@code -m}, the logs folder holds one {@code qlogg-<pid>.log} and no lock
   * file, and the shutdown hook's line after SIGTERM reached it.
   */
  private static void assertOnlyTheLogFile(Path logs) throws IOException {
    List<Path> files = new ArrayList<Path>();
    try (DirectoryStream<Path> entries = Files.newDirectoryStream(logs)) {
      for (Path entry : entries) {
        files.add(entry);
      }
    }
    assertEquals(1, files.size(), files.toString());
    Path file = files.get(0);
    assertTrue(file.getFileName().toString().matches("qlogg-[0-9]+\\.log"), file.toString());
    List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
    System.out.println("Log file " + file.getFileName() + ", first lines:");
    for (int i = 0; i < Math.min(5, lines.size()); i++) {
      System.out.println("  " + lines.get(i));
    }
    boolean hook = false;
    for (String line : lines) {
      hook |= line.contains("Exit requested by the system; quitting");
    }
    assertTrue(hook, "no shutdown hook line in " + file);
  }

  @Test
  void linuxBundleRuntimeSupportsTheEncodingMenu() throws Exception {
    Path home = unpackLinuxBundle();
    Path bin = home.resolve("runtime").resolve("bin");
    assertTrue(Files.isRegularFile(bin.resolve("java")), bin.toString());
    assertFalse(Files.exists(bin.resolve("keytool")), "keytool in " + bin);
    List<String> command = new ArrayList<String>();
    command.add(home.resolve("runtime").resolve("bin").resolve("java").toString());
    command.add("-cp");
    command.add(
        Path.of(CharsetProbe.class.getProtectionDomain().getCodeSource().getLocation().toURI())
            .toString());
    command.add(CharsetProbe.class.getName());
    command.addAll(EncodingChoices.COMMON_NAMES);
    try (ChildRun run = new ChildRun(command, Map.of(), false)) {
      assertNotNull(run.await(Pattern.compile("^done$")), run.describe());
      assertEquals(List.of("module jdk.charsets", "done"), run.seen, run.describe());
    }
  }
}
