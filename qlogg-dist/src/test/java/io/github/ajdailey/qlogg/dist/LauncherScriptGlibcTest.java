package io.github.ajdailey.qlogg.dist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code src/bin/qlogg} refusing a glibc older than 2.34 with exit status 5, run under each of
 * {@code /bin/sh}, {@code dash} and {@code bash} found, with a PATH of stubs: {@code getconf}
 * prints {@code $GETCONF}, each dialog tool writes its arguments to a file, and {@code
 * runtime/bin/java} prints {@code java}.
 */
@EnabledOnOs(OS.LINUX)
class LauncherScriptGlibcTest {
  private static final long BOUND_SECONDS = 60;
  private static final String OLD =
      "QLogg needs glibc 2.34 or later (Ubuntu 22.04, Debian 12, RHEL 9 or newer). This system"
          + " has glibc 2.31.";

  @TempDir Path temp;

  private Path home;
  private Path stubs;
  private Path shown;

  @BeforeEach
  void stub() throws IOException {
    home = Files.createDirectory(temp.resolve("home")).toRealPath();
    Path script =
        Files.copy(
            Path.of("src", "bin", "qlogg"),
            Files.createDirectory(home.resolve("bin")).resolve("qlogg"));
    executable(script);
    executable(
        Files.writeString(
            Files.createDirectories(home.resolve("runtime").resolve("bin")).resolve("java"),
            "#!/bin/sh\necho java\n"));
    stubs = Files.createDirectory(temp.resolve("stubs"));
    for (String tool : List.of("uname", "readlink", "mkdir")) {
      Path real = Path.of("/usr/bin", tool);
      Files.createSymbolicLink(
          stubs.resolve(tool), Files.exists(real) ? real : Path.of("/bin", tool));
    }
    shown = temp.resolve("shown");
  }

  @Test
  void refusesGlibc231WithTheMessageAndZenity() throws Exception {
    addGetconf();
    for (String tool : List.of("zenity", "kdialog", "xmessage")) {
      addDialog(tool);
    }
    for (String shell : shells()) {
      Files.deleteIfExists(shown);
      assertEquals(List.of(OLD), launch(shell, 5, "glibc 2.31", Map.of("DISPLAY", ":0")), shell);
      assertEquals(List.of("zenity", "--error", "--title=QLogg", "--text=" + OLD), dialog(), shell);
    }
  }

  @Test
  void fallsBackToKdialogThenXmessage() throws Exception {
    addGetconf();
    addDialog("kdialog");
    addDialog("xmessage");
    for (String shell : shells()) {
      Files.deleteIfExists(shown);
      launch(shell, 5, "glibc 2.31", Map.of("WAYLAND_DISPLAY", "wayland-0"));
      assertEquals(List.of("kdialog", "--title", "QLogg", "--error", OLD), dialog(), shell);
    }
    Files.delete(stubs.resolve("kdialog"));
    for (String shell : shells()) {
      Files.deleteIfExists(shown);
      launch(shell, 5, "glibc 2.31", Map.of("DISPLAY", ":0"));
      assertEquals(List.of("xmessage", "-center", OLD), dialog(), shell);
    }
  }

  @Test
  void showsNoDialogWithoutADisplayOrATool() throws Exception {
    addGetconf();
    for (String shell : shells()) {
      assertEquals(List.of(OLD), launch(shell, 5, "glibc 2.31", Map.of("DISPLAY", ":0")), shell);
    }
    addDialog("zenity");
    for (String shell : shells()) {
      assertEquals(List.of(OLD), launch(shell, 5, "glibc 2.31", Map.of()), shell);
    }
    assertFalse(Files.exists(shown));
  }

  @Test
  void refusesAnOlderMajorRelease() throws Exception {
    addGetconf();
    for (String shell : shells()) {
      assertEquals(
          List.of(OLD.replace("2.31.", "1.99.")), launch(shell, 5, "glibc 1.99", Map.of()), shell);
    }
  }

  @Test
  void startsJavaOnGlibc234AndLater() throws Exception {
    addGetconf();
    addDialog("zenity");
    for (String shell : shells()) {
      for (String output : List.of("glibc 2.34", "glibc 2.39", "glibc 3.0", "glibc 2.100")) {
        assertEquals(
            List.of("java"), launch(shell, 0, output, Map.of("DISPLAY", ":0")), shell + output);
      }
    }
    assertFalse(Files.exists(shown));
  }

  @Test
  void startsJavaWhenGlibcIsUnknown() throws Exception {
    for (String shell : shells()) {
      assertEquals(List.of("java"), launch(shell, 0, "", Map.of()), shell + " without getconf");
    }
    addGetconf();
    for (String shell : shells()) {
      for (String output : List.of("", "musl libc 1.2.4", "glibc x.31", "glibc 2.", "glibc .9")) {
        assertEquals(List.of("java"), launch(shell, 0, output, Map.of()), shell + output);
      }
    }
  }

  private void addGetconf() throws IOException {
    executable(
        Files.writeString(stubs.resolve("getconf"), "#!/bin/sh\nprintf '%s\\n' \"$GETCONF\"\n"));
  }

  private void addDialog(String tool) throws IOException {
    executable(
        Files.writeString(
            stubs.resolve(tool),
            "#!/bin/sh\nprintf '%s\\n' \"${0##*/}\" \"$@\" >\"$SHOWN.tmp\"\n"
                + "mv \"$SHOWN.tmp\" \"$SHOWN\"\n"));
    Path mv = Path.of("/usr/bin/mv");
    if (!Files.exists(stubs.resolve("mv"))) {
      Files.createSymbolicLink(stubs.resolve("mv"), Files.exists(mv) ? mv : Path.of("/bin/mv"));
    }
  }

  /** The dialog tool's arguments, polled for since the script starts it in the background. */
  private List<String> dialog() throws Exception {
    long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(BOUND_SECONDS);
    while (!Files.exists(shown)) {
      assertTrue(System.nanoTime() < end, "no dialog started");
      Thread.sleep(20);
    }
    return Files.readAllLines(shown, StandardCharsets.UTF_8);
  }

  /** Runs the script with PATH holding only the stubs, asserts the status, returns the output. */
  private List<String> launch(String shell, int status, String getconf, Map<String, String> env)
      throws Exception {
    List<String> command = List.of(shell, home.resolve("bin").resolve("qlogg").toString());
    ProcessBuilder builder =
        new ProcessBuilder(command).directory(temp.toFile()).redirectErrorStream(true);
    Map<String, String> environment = new HashMap<>(env);
    environment.put("PATH", stubs.toString());
    environment.put("GETCONF", getconf);
    environment.put("SHOWN", shown.toString());
    builder.environment().clear();
    builder.environment().putAll(environment);
    File log = File.createTempFile("launch", ".log", temp.toFile());
    Process process = builder.redirectOutput(log).start();
    assertTrue(process.waitFor(BOUND_SECONDS, TimeUnit.SECONDS), command.toString());
    List<String> lines = Files.readAllLines(log.toPath(), StandardCharsets.UTF_8);
    assertEquals(status, process.exitValue(), shell + lines);
    return lines;
  }

  private static void executable(Path file) throws IOException {
    Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwx------"));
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
}
