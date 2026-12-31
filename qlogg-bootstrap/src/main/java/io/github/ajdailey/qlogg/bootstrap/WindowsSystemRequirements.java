package io.github.ajdailey.qlogg.bootstrap;

import java.io.IOException;
import java.io.PrintStream;
import java.util.Map;

/**
 * The Windows requirements: none beyond Java 21, which {@link Main} checks. {@link #report} writes
 * the message to standard error and shows it in a message box, since {@code qlogg.cmd} and {@code
 * qlogg.exe} give Java no console to print to. A launch from a terminal, or with {@code CI} set,
 * shows no box.
 */
final class WindowsSystemRequirements implements SystemRequirements {
  private final Map<String, String> env;
  private final PrintStream err;
  private final boolean terminal;
  private final Box box;

  /** Shows a message to the user. */
  interface Box {
    /**
     * Shows a message and returns once the user closes it.
     *
     * @param message the text
     * @throws IOException when the box cannot be shown
     */
    void show(String message) throws IOException;
  }

  /**
   * Creates the check.
   *
   * @param env the environment, read for {@code CI}
   * @param err where {@link #report} writes the message
   * @param terminal true when the launch came from a terminal
   * @param box shows the message
   */
  WindowsSystemRequirements(Map<String, String> env, PrintStream err, boolean terminal, Box box) {
    this.env = env;
    this.err = err;
    this.terminal = terminal;
    this.box = box;
  }

  @Override
  public String check() {
    return null;
  }

  @Override
  public void report(String message) {
    err.println(message);
    String ci = env.get("CI");
    if (terminal || (ci != null && !ci.isEmpty())) {
      return;
    }
    try {
      box.show(message);
    } catch (IOException e) {
      err.println(e.getMessage());
    }
  }
}
