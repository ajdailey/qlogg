package io.github.ajdailey.qlogg.dist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code src/macos/qlogg}, placed at {@code QLogg.app/Contents/Resources/bin/qlogg} beside a stub
 * {@code Contents/MacOS/QLogg} that prints {@code $0} and its arguments: started through links, it
 * runs the stub by its real path in the bundle with the arguments unchanged.
 */
@EnabledOnOs({OS.LINUX, OS.MAC})
class MacCommandLineScriptTest {
  private static final List<String> ARGS = List.of("-f", "a b.log", "", "--", "-v");

  @TempDir Path temp;

  private Path script;
  private Path launcher;

  @BeforeEach
  void bundle() throws IOException {
    Path contents = temp.resolve("real").resolve("QLogg.app").resolve("Contents");
    script =
        Files.copy(
            Path.of("src", "macos", "qlogg"),
            Files.createDirectories(contents.resolve("Resources").resolve("bin")).resolve("qlogg"));
    launcher =
        Files.writeString(
            Files.createDirectories(contents.resolve("MacOS")).resolve("QLogg"),
            "#!/bin/sh\necho \"exe $0\"\nfor a do echo \"arg $a\"; done\n");
    Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"));
    Files.setPosixFilePermissions(launcher, PosixFilePermissions.fromString("rwxr-xr-x"));
    // A linked folder on the app's path, as /Applications may be.
    Files.createSymbolicLink(temp.resolve("Applications"), temp.resolve("real"));
  }

  private List<String> run(Path start) throws IOException, InterruptedException {
    List<String> command = new ArrayList<String>();
    command.add(start.toString());
    command.addAll(ARGS);
    Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
    String output;
    try (InputStream in = process.getInputStream()) {
      output = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
    assertTrue(process.waitFor(30, TimeUnit.SECONDS), "the script did not end");
    assertEquals(0, process.exitValue(), output);
    return List.of(output.split("\n", -1));
  }

  private List<String> expected() throws IOException {
    List<String> lines = new ArrayList<String>();
    lines.add("exe " + launcher.toRealPath());
    for (String arg : ARGS) {
      lines.add("arg " + arg);
    }
    lines.add("");
    return lines;
  }

  @Test
  void absoluteLinkRunsTheBundleLauncher() throws Exception {
    Path bin = Files.createDirectory(temp.resolve("bin"));
    Path link =
        Files.createSymbolicLink(
            bin.resolve("qlogg"),
            temp.resolve("Applications")
                .resolve("QLogg.app")
                .resolve("Contents")
                .resolve("Resources")
                .resolve("bin")
                .resolve("qlogg"));
    assertEquals(expected(), run(link));
  }

  @Test
  void relativeLinkChainRunsTheBundleLauncher() throws Exception {
    Path bin = Files.createDirectory(temp.resolve("bin"));
    Files.createSymbolicLink(
        bin.resolve("app-qlogg"),
        Path.of("..", "Applications", "QLogg.app", "Contents", "Resources", "bin", "qlogg"));
    Path link = Files.createSymbolicLink(bin.resolve("qlogg"), Path.of("app-qlogg"));
    assertEquals(expected(), run(link));
  }

  @Test
  void scriptRunsTheBundleLauncherDirectly() throws Exception {
    assertEquals(expected(), run(script));
  }
}
