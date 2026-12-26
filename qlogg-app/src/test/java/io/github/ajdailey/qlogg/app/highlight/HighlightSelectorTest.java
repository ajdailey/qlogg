package io.github.ajdailey.qlogg.app.highlight;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class HighlightSelectorTest {
  @Test
  void aGlobMatchesTheFileName() {
    HighlightSelector selector = new HighlightSelector("*.{log,txt}", "", "mock");
    assertTrue(selector.matchesName("app.log"));
    assertFalse(selector.matchesName("app.csv"));
    assertFalse(new HighlightSelector("[abc", "", "mock").matchesName("a"));
    assertFalse(new HighlightSelector("", "x", "mock").matchesName("x"));
  }

  /**
   * Regression: the platform's glob matcher backtracked on this pattern and froze the UI thread.
   */
  @Test
  void aHostileGlobReturnsWithinTheBound() {
    final HighlightSelector selector =
        new HighlightSelector("*a*a*a*a*a*a*a*a*a*a*a*a*b", "", "mock");
    final String name = "a".repeat(4_000) + ".log";
    assertTimeoutPreemptively(
        Duration.ofSeconds(30),
        new Executable() {
          @Override
          public void execute() {
            assertFalse(selector.matchesName(name));
          }
        });
  }
}
