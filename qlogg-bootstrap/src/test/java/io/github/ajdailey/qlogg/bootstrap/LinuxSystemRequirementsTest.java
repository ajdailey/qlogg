package io.github.ajdailey.qlogg.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The glibc parse and comparison, and check and report against recorded commands. */
class LinuxSystemRequirementsTest {
  private static final String OLD =
      "QLogg needs glibc 2.34 or later (Ubuntu 22.04, Debian 12, RHEL 9 or newer). This system"
          + " has glibc 2.31.";
  private static final List<String> ZENITY =
      List.of("zenity", "--error", "--no-markup", "--title=QLogg", "--text=" + OLD);
  private static final List<String> KDIALOG =
      List.of("kdialog", "--title", "QLogg", "--error", "<qt>" + OLD + "</qt>");
  private static final List<String> XMESSAGE = List.of("xmessage", "-center", OLD);

  private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

  @ParameterizedTest
  @CsvSource({
    "'glibc 2.31', 2, 31",
    "'glibc 2.34\n', 2, 34",
    "'glibc 2.35.1', 2, 35",
    "'glibc 3.0', 3, 0",
    "'  glibc 2.9  ', 2, 9"
  })
  void parsesGetconfOutput(String output, int major, int minor) {
    assertEquals(
        new LinuxSystemRequirements.Release(major, minor), LinuxSystemRequirements.parse(output));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "glibc",
        "glibc 2",
        "glibc .31",
        "glibc 2.",
        "glibc x.31",
        "glibc 2.x",
        "glibc 1234567.1",
        "musl libc 1.2.4",
        "GNU_LIBC_VERSION: unknown"
      })
  void rejectsOtherOutput(String output) {
    assertNull(LinuxSystemRequirements.parse(output));
  }

  @Test
  void rejectsNoOutput() {
    assertNull(LinuxSystemRequirements.parse(null));
  }

  @ParameterizedTest
  @CsvSource({
    "1, 99, true",
    "2, 9, true",
    "2, 33, true",
    "2, 34, false",
    "2, 100, false",
    "3, 0, false"
  })
  void comparesWith234(int major, int minor, boolean older) {
    assertEquals(
        older, LinuxSystemRequirements.older(new LinuxSystemRequirements.Release(major, minor)));
  }

  @Test
  void passesOnGlibc234() {
    Recorder commands = new Recorder("glibc 2.34\n", Set.of("zenity"));
    assertNull(requirements(Map.of("DISPLAY", ":0"), commands).check());
    assertEquals(List.of(List.of("getconf", "GNU_LIBC_VERSION")), commands.ran);
    assertTrue(commands.tried.isEmpty());
  }

  @Test
  void passesWithoutGetconfOrOnOtherOutput() {
    for (String output : new String[] {null, "musl libc 1.2.4"}) {
      Recorder commands = new Recorder(output, Set.of("zenity"));
      assertNull(requirements(Map.of("DISPLAY", ":0"), commands).check(), output);
    }
  }

  @Test
  void failsOnGlibc231WithTheSystemRelease() {
    Recorder commands = new Recorder("glibc 2.31\n", Set.of());
    assertEquals(OLD, requirements(Map.of(), commands).check());
    assertTrue(commands.tried.isEmpty());
  }

  @Test
  void reportsOnStandardErrorAndInZenity() {
    Recorder commands = new Recorder(null, Set.of("zenity", "kdialog", "xmessage"));
    requirements(Map.of("DISPLAY", ":0"), commands).report(OLD);
    assertEquals(OLD + System.lineSeparator(), err());
    assertEquals(List.of(ZENITY), commands.started);
  }

  /** The arguments that zenity 3.42 and 4.2 and kdialog were seen to show as the path below. */
  @Test
  void aPathReachesEachDialogSoThatItShowsAsWritten() {
    String message = "mock /a&b/<b>x</b>/c\\new";
    Recorder zenity = new Recorder(null, Set.of("zenity"));
    requirements(Map.of("DISPLAY", ":0"), zenity).report(message);
    assertEquals(
        List.of("zenity", "--error", "--no-markup", "--title=QLogg", "--text=" + message),
        zenity.started.get(0));
    Recorder kde = new Recorder(null, Set.of("kdialog"));
    requirements(Map.of("DISPLAY", ":0"), kde).report(message);
    assertEquals("<qt>mock /a&amp;b/&lt;b&gt;x&lt;/b&gt;/c\\\\new</qt>", kde.started.get(0).get(4));
  }

  @Test
  void fallsBackToKdialogThenXmessage() {
    Recorder kde = new Recorder(null, Set.of("kdialog", "xmessage"));
    requirements(Map.of("WAYLAND_DISPLAY", "wayland-0"), kde).report(OLD);
    assertEquals(List.of(ZENITY, KDIALOG), kde.tried);
    assertEquals(List.of(KDIALOG), kde.started);

    Recorder x11 = new Recorder(null, Set.of("xmessage"));
    requirements(Map.of("DISPLAY", ":0"), x11).report(OLD);
    assertEquals(List.of(ZENITY, KDIALOG, XMESSAGE), x11.tried);
    assertEquals(List.of(XMESSAGE), x11.started);
  }

  @Test
  void reportsOnStandardErrorAloneWithoutADialogTool() {
    Recorder commands = new Recorder(null, Set.of());
    requirements(Map.of("DISPLAY", ":0"), commands).report(OLD);
    assertEquals(OLD + System.lineSeparator(), err());
    assertEquals(3, commands.tried.size());
  }

  @Test
  void showsNoDialogWithoutADisplay() {
    for (Map<String, String> env :
        List.of(Map.<String, String>of(), Map.of("DISPLAY", "", "WAYLAND_DISPLAY", ""))) {
      Recorder commands = new Recorder(null, Set.of("zenity"));
      requirements(env, commands).report(OLD);
      assertTrue(commands.tried.isEmpty(), env.toString());
    }
    assertFalse(err().isEmpty());
  }

  @Test
  @EnabledOnOs(OS.LINUX)
  void systemCommandsRunGetconfAndReportAMissingProgram() {
    LinuxSystemRequirements.Release release =
        LinuxSystemRequirements.parse(
            LinuxSystemRequirements.SYSTEM.output(List.of("getconf", "GNU_LIBC_VERSION")));
    assertFalse(release == null || LinuxSystemRequirements.older(release), String.valueOf(release));
    assertNull(LinuxSystemRequirements.SYSTEM.output(List.of("false")));
    assertNull(LinuxSystemRequirements.SYSTEM.output(List.of("qlogg-mock-missing")));
    assertFalse(LinuxSystemRequirements.SYSTEM.start(List.of("qlogg-mock-missing")));
  }

  private LinuxSystemRequirements requirements(Map<String, String> env, Recorder commands) {
    return new LinuxSystemRequirements(
        env, new PrintStream(bytes, true, StandardCharsets.UTF_8), commands);
  }

  private String err() {
    return bytes.toString(StandardCharsets.UTF_8);
  }

  /** Returns a fixed getconf output and starts only the installed programs. */
  private static final class Recorder implements LinuxSystemRequirements.Commands {
    final List<List<String>> ran = new ArrayList<>();
    final List<List<String>> tried = new ArrayList<>();
    final List<List<String>> started = new ArrayList<>();
    private final String getconf;
    private final Set<String> installed;

    Recorder(String getconf, Set<String> installed) {
      this.getconf = getconf;
      this.installed = installed;
    }

    @Override
    public String output(List<String> command) {
      ran.add(command);
      return getconf;
    }

    @Override
    public boolean start(List<String> command) {
      tried.add(command);
      if (!installed.contains(command.get(0))) {
        return false;
      }
      started.add(command);
      return true;
    }
  }
}
