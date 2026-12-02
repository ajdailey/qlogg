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
 * {@code src/bin/qlogg} pointing {@code MESA_SHADER_CACHE_DIR} and {@code
 * __GL_SHADER_DISK_CACHE_PATH} at {@code <settings>/cache/shaders} in explicit and portable mode,
 * run under each of {@code /bin/sh}, {@code dash} and {@code bash} found, against a stub {@code
 * runtime/bin/java} that prints both variables.
 */
@EnabledOnOs(OS.LINUX)
class LauncherScriptShaderCacheTest {
  private static final long BOUND_SECONDS = 60;
  private static final String MESA = "MESA_SHADER_CACHE_DIR";
  private static final String NVIDIA = "__GL_SHADER_DISK_CACHE_PATH";

  @TempDir Path temp;

  private Path home;
  private Path user;

  @BeforeEach
  void stub() throws IOException {
    home = Files.createDirectory(temp.resolve("home")).toRealPath();
    Path script =
        Files.copy(
            Path.of("src", "bin", "qlogg"),
            Files.createDirectory(home.resolve("bin")).resolve("qlogg"));
    Path java =
        Files.writeString(
            Files.createDirectories(home.resolve("runtime").resolve("bin")).resolve("java"),
            "#!/bin/sh\n"
                + "printf 'mesa=%s\\n' \"${"
                + MESA
                + "-unset}\"\n"
                + "printf 'nvidia=%s\\n' \"${"
                + NVIDIA
                + "-unset}\"\n");
    Files.setPosixFilePermissions(java, PosixFilePermissions.fromString("rwx------"));
    Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwx------"));
    user = Files.createDirectory(temp.resolve("user")).toRealPath();
  }

  @Test
  void leavesBothUnsetInPerUserMode() throws Exception {
    for (String shell : shells()) {
      assertEquals(lines("unset", "unset"), launch(shell, Map.of(), "-m"), shell);
      assertEquals(
          lines("unset", "unset"), launch(shell, Map.of(), "-m", "--", "--settings", "x"), shell);
    }
    assertFalse(Files.exists(home.resolve("cache")));
  }

  @Test
  void pointsBothIntoThePortableFolder() throws Exception {
    for (String marker : List.of("portable.txt", "qlogg.conf", "bin/portable.txt")) {
      Path file = Files.writeString(home.resolve(marker), "mock\n");
      Path shaders = file.getParent().resolve("cache").resolve("shaders");
      for (String shell : shells()) {
        assertEquals(
            lines(shaders.toString(), shaders.toString()),
            launch(shell, Map.of(), "-m"),
            shell + " " + marker);
      }
      assertTrue(Files.isDirectory(shaders), marker);
      assertEquals(
          "rwx------",
          PosixFilePermissions.toString(Files.getPosixFilePermissions(shaders)),
          marker);
      Files.delete(file);
    }
  }

  @Test
  void pointsBothIntoTheExplicitFolderBeforePortable() throws Exception {
    Files.writeString(home.resolve("portable.txt"), "mock\n");
    Path explicit = Files.createDirectory(user.resolve("explicit"));
    String shaders = explicit.resolve("cache").resolve("shaders").toString();
    for (String shell : shells()) {
      assertEquals(
          lines(shaders, shaders),
          launch(shell, Map.of(), "--settings", "other", "--settings", explicit.toString()),
          shell);
      assertEquals(
          lines(shaders, shaders),
          launch(shell, Map.of(), "--settings=explicit", "--", "--settings=x"),
          shell);
    }
    assertTrue(Files.isDirectory(explicit.resolve("cache").resolve("shaders")));
    assertFalse(Files.exists(home.resolve("cache")));
  }

  @Test
  void createsNoFolderForAMissingExplicitDirectory() throws Exception {
    Path missing = user.resolve("missing");
    String shaders = missing.resolve("cache").resolve("shaders").toString();
    for (String shell : shells()) {
      assertEquals(
          lines(shaders, shaders),
          launch(shell, Map.of(), "--settings", missing.toString()),
          shell);
    }
    assertFalse(Files.exists(missing));
  }

  @Test
  void keepsAVariableAlreadySet() throws Exception {
    Files.writeString(home.resolve("portable.txt"), "mock\n");
    String shaders = home.resolve("cache").resolve("shaders").toString();
    for (String shell : shells()) {
      assertEquals(
          lines("/mock/mesa", shaders), launch(shell, Map.of(MESA, "/mock/mesa"), "-m"), shell);
      assertEquals(lines(shaders, ""), launch(shell, Map.of(NVIDIA, ""), "-m"), shell);
    }
  }

  private static List<String> lines(String mesa, String nvidia) {
    return List.of("mesa=" + mesa, "nvidia=" + nvidia);
  }

  /** Runs the script under shell from {@link #user} with args and env added to PATH alone. */
  private List<String> launch(String shell, Map<String, String> env, String... args)
      throws Exception {
    List<String> command = new ArrayList<>();
    command.add(shell);
    command.add(home.resolve("bin").resolve("qlogg").toString());
    command.addAll(List.of(args));
    ProcessBuilder builder =
        new ProcessBuilder(command).directory(user.toFile()).redirectErrorStream(true);
    Map<String, String> environment = new HashMap<>(env);
    environment.put("PATH", "/usr/bin:/bin");
    builder.environment().clear();
    builder.environment().putAll(environment);
    File log = File.createTempFile("launch", ".log", temp.toFile());
    Process process = builder.redirectOutput(log).start();
    assertTrue(process.waitFor(BOUND_SECONDS, TimeUnit.SECONDS), command.toString());
    List<String> lines = Files.readAllLines(log.toPath(), StandardCharsets.UTF_8);
    assertEquals(0, process.exitValue(), shell + lines);
    return lines;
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
