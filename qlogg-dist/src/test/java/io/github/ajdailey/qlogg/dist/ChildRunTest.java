package io.github.ajdailey.qlogg.dist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class ChildRunTest {
  /**
   * A child that prints and exits at once: an await that matches nothing still consumes its output
   * before it returns, though the process has exited before the reader queued a line.
   */
  @Test
  void exitedChildKeepsItsOutput() throws Exception {
    Path classes =
        Path.of(CharsetProbe.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    List<String> command =
        List.of(
            Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-cp",
            classes.toString(),
            CharsetProbe.class.getName());
    try (ChildRun run = new ChildRun(command, Map.of(), false)) {
      assertTrue(run.process.waitFor(ChildRun.BOUND_SECONDS, TimeUnit.SECONDS), run.describe());
      assertNull(run.await(Pattern.compile("^no such line$")), run.describe());
      assertTrue(run.seen.contains("done"), run.describe());
      assertTrue(run.awaitEnd(), run.describe());
      assertEquals(0, run.process.exitValue(), run.describe());
    }
  }
}
