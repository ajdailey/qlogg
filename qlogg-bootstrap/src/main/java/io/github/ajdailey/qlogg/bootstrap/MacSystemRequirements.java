package io.github.ajdailey.qlogg.bootstrap;

/** The macOS requirements: none beyond Java 21, which {@link Main} checks. */
final class MacSystemRequirements implements SystemRequirements {
  @Override
  public String check() {
    return null;
  }

  @Override
  public void report(String message) {}
}
