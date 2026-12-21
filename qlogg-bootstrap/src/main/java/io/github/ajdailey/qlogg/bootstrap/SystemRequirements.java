package io.github.ajdailey.qlogg.bootstrap;

import java.io.PrintStream;
import java.util.Map;

/**
 * The platform's checks that must pass before SWT loads, one implementation per platform, chosen by
 * {@link #of}.
 */
interface SystemRequirements {
  /**
   * Checks the running system.
   *
   * @return the message for a failed requirement, without a line terminator, or null when QLogg can
   *     start
   */
  String check();

  /**
   * Shows a failure from {@link #check} to the user.
   *
   * @param message the message {@link #check} returned
   */
  void report(String message);

  /**
   * Returns the implementation for a target.
   *
   * @param target the running platform
   * @param env the environment
   * @param err where a report writes the message
   * @return the target's implementation
   */
  static SystemRequirements of(Target target, Map<String, String> env, PrintStream err) {
    return switch (target) {
      case LINUX_X86_64, LINUX_AARCH64 ->
          new LinuxSystemRequirements(env, err, LinuxSystemRequirements.SYSTEM);
      case WINDOWS_X86_64, WINDOWS_AARCH64 -> new WindowsSystemRequirements();
      case MACOS_X86_64, MACOS_AARCH64 -> new MacSystemRequirements();
    };
  }
}
