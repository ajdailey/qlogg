package io.github.ajdailey.qlogg.bootstrap;

/**
 * Whether this process was started from a terminal, where standard error reaches the user. On Java
 * 22 and later {@link System#console()} can be present without one, so a launch there that leaves
 * {@value #PROPERTY} unset can count as started from a terminal.
 */
final class LaunchTerminal {
  /**
   * The system property that decides when set. {@code qlogg.cmd} sets it to {@code false}, and the
   * macOS relaunch passes the parent's answer, which the child cannot tell from its piped standard
   * input; the launcher reads it too.
   */
  static final String PROPERTY = "qlogg.terminal";

  private LaunchTerminal() {}

  /**
   * Reports whether this process was started from a terminal.
   *
   * @return the answer of {@value #PROPERTY} when set, else whether a console is present
   */
  static boolean attached() {
    String given = System.getProperty(PROPERTY);
    return given == null ? System.console() != null : Boolean.parseBoolean(given);
  }
}
