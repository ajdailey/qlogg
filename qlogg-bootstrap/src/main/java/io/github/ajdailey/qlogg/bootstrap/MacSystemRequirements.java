package io.github.ajdailey.qlogg.bootstrap;

import java.io.PrintStream;

/** The macOS requirements: none beyond Java 21, which {@link Main} checks. */
final class MacSystemRequirements implements SystemRequirements {
  private final PrintStream err;

  /**
   * Creates the check.
   *
   * @param err where {@link #report} writes the message
   */
  MacSystemRequirements(PrintStream err) {
    this.err = err;
  }

  @Override
  public String check() {
    return null;
  }

  @Override
  public void report(String message) {
    err.println(message);
  }
}
