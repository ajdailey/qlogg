package io.github.ajdailey.qlogg.app.cli;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LaunchTerminalTest {
  @Test
  void thePropertyDecidesWhenSet() {
    assertTrue(LaunchTerminal.attached("true", false));
    assertFalse(LaunchTerminal.attached("false", true));
  }

  @Test
  void theConsoleDecidesWithoutTheProperty() {
    assertTrue(LaunchTerminal.attached(null, true));
    assertFalse(LaunchTerminal.attached(null, false));
  }

  @Test
  void aNonEmptyCiVariableMarksCi() {
    assertTrue(LaunchTerminal.underCi("true"));
    assertFalse(LaunchTerminal.underCi(""));
    assertFalse(LaunchTerminal.underCi(null));
  }
}
