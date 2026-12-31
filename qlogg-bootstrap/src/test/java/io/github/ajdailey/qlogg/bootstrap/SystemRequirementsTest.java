package io.github.ajdailey.qlogg.bootstrap;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** The implementation chosen per target, and the Windows and macOS checks and reports. */
class SystemRequirementsTest {
  private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
  private final PrintStream err = new PrintStream(bytes, true, StandardCharsets.UTF_8);

  @ParameterizedTest
  @EnumSource(Target.class)
  void choosesOneClassPerPlatform(Target target) {
    Class<?> expected =
        target.isWindows()
            ? WindowsSystemRequirements.class
            : target.isMac() ? MacSystemRequirements.class : LinuxSystemRequirements.class;
    assertEquals(
        expected, SystemRequirements.of(target, Map.of(), System.err).getClass(), target.id());
  }

  @Test
  void macPassesAndReportsOnStandardError() {
    SystemRequirements requirements = new MacSystemRequirements(err);
    assertNull(requirements.check());
    requirements.report("mock failure");
    assertEquals("mock failure" + System.lineSeparator(), printed());
  }

  /** Regression: under {@code qlogg.cmd} a failure ended with no window and no message. */
  @Test
  void windowsReportsOnStandardErrorAndInABox() {
    RecordingBox box = new RecordingBox(null);
    SystemRequirements requirements =
        new WindowsSystemRequirements(Map.of("CI", ""), err, false, box);
    assertNull(requirements.check());
    requirements.report("mock failure");
    assertEquals("mock failure" + System.lineSeparator(), printed());
    assertEquals(List.of("mock failure"), box.shown);
  }

  @Test
  void windowsShowsNoBoxFromATerminalOrUnderCi() {
    RecordingBox box = new RecordingBox(null);
    new WindowsSystemRequirements(Map.of(), err, true, box).report("mock one");
    new WindowsSystemRequirements(Map.of("CI", "true"), err, false, box).report("mock two");
    assertEquals(List.of(), box.shown);
    assertEquals(
        "mock one" + System.lineSeparator() + "mock two" + System.lineSeparator(), printed());
  }

  @Test
  void windowsPrintsWhyABoxCannotShow() {
    RecordingBox box = new RecordingBox(new IOException("mock refusal"));
    new WindowsSystemRequirements(Map.of(), err, false, box).report("mock failure");
    assertEquals(
        "mock failure" + System.lineSeparator() + "mock refusal" + System.lineSeparator(),
        printed());
  }

  /** Links the call without showing a box, which would wait for a user. */
  @Test
  @EnabledOnOs(OS.WINDOWS)
  void windowsMessageBoxLinks() throws Exception {
    assertNotNull(WindowsMessageBox.link(WindowsMessageBox.FOREIGN));
  }

  @Test
  void messageBoxTextIsZeroTerminatedUtf16() throws Exception {
    Class<?> arenas = Class.forName(WindowsMessageBox.FOREIGN + "Arena");
    Object arena = arenas.getMethod("ofConfined").invoke(null);
    try {
      Object segment = WindowsMessageBox.utf16(arena, "a\u65e5");
      ByteBuffer buffer =
          (ByteBuffer)
              Class.forName(WindowsMessageBox.FOREIGN + "MemorySegment")
                  .getMethod("asByteBuffer")
                  .invoke(segment);
      byte[] bytes = new byte[buffer.remaining()];
      buffer.get(bytes);
      assertArrayEquals(new byte[] {'a', 0, (byte) 0xe5, 0x65, 0, 0}, bytes);
    } finally {
      arenas.getMethod("close").invoke(arena);
    }
  }

  private String printed() {
    return bytes.toString(StandardCharsets.UTF_8);
  }

  /** Records the messages, or fails each with a given exception. */
  private static final class RecordingBox implements WindowsSystemRequirements.Box {
    final List<String> shown = new ArrayList<String>();
    private final IOException failure;

    RecordingBox(IOException failure) {
      this.failure = failure;
    }

    @Override
    public void show(String message) throws IOException {
      if (failure != null) {
        throw failure;
      }
      shown.add(message);
    }
  }
}
