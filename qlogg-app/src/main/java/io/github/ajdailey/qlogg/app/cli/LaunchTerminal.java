package io.github.ajdailey.qlogg.app.cli;

/**
 * Whether a launch can show a message box: not when started from a terminal, where standard error
 * reaches the user, and not under CI, where no one dismisses it.
 *
 * <p>The system property {@value #PROPERTY}, {@code true} or {@code false}, decides when set:
 * {@code qlogg.cmd} sets it to {@code false}, since javaw prints nothing to an interactive console,
 * and the macOS relaunch passes the parent's answer, since the child's standard input is a pipe.
 * Otherwise {@link System#console()} decides: on Java 21 it is present when standard input and
 * output are both terminals. On Java 22 and later it can be present with the streams redirected, so
 * a launch there can skip the box and keep only standard error.
 */
public final class LaunchTerminal {
  /** The system property that overrides the console check. */
  public static final String PROPERTY = "qlogg.terminal";

  private LaunchTerminal() {}

  /**
   * Reports whether this process was started from a terminal.
   *
   * @return true when {@value #PROPERTY} is {@code true}, or it is unset and a console is present
   */
  public static boolean attached() {
    return attached(System.getProperty(PROPERTY), System.console() != null);
  }

  /**
   * Reports whether a launch was started from a terminal.
   *
   * @param property the value of {@value #PROPERTY}, or null
   * @param console true when a console is present
   * @return the property's answer when set, else {@code console}
   */
  static boolean attached(String property, boolean console) {
    return property == null ? console : Boolean.parseBoolean(property);
  }

  /**
   * Reports whether this process runs under CI.
   *
   * @return true when the environment variable {@code CI} is set and not empty
   */
  public static boolean underCi() {
    return underCi(System.getenv("CI"));
  }

  /**
   * Reports whether a {@code CI} value marks a CI run.
   *
   * @param ci the variable's value, or null
   * @return true when it is not null or empty
   */
  static boolean underCi(String ci) {
    return ci != null && !ci.isEmpty();
  }
}
