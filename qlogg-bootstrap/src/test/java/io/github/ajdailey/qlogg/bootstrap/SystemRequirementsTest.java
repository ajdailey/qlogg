package io.github.ajdailey.qlogg.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** The implementation chosen per target, and the Windows and macOS no-ops. */
class SystemRequirementsTest {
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
  void windowsChecksAndReportsNothing() {
    assertNoOp(new WindowsSystemRequirements());
  }

  @Test
  void macChecksAndReportsNothing() {
    assertNoOp(new MacSystemRequirements());
  }

  private static void assertNoOp(SystemRequirements requirements) {
    assertNull(requirements.check());
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    PrintStream saved = System.err;
    try (PrintStream err = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
      System.setErr(err);
      requirements.report("mock");
    } finally {
      System.setErr(saved);
    }
    assertEquals("", bytes.toString(StandardCharsets.UTF_8));
  }
}
