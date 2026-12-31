package io.github.ajdailey.qlogg.bootstrap;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * The Linux requirement: glibc 2.34 or later, the floor of the SWT natives. Below it the natives
 * fail to load and no window opens. {@link #report} writes the message to standard error and shows
 * it in the first desktop dialog tool that starts: {@code zenity}, {@code kdialog}, then {@code
 * xmessage}, only when {@code DISPLAY} or {@code WAYLAND_DISPLAY} is set.
 */
final class LinuxSystemRequirements implements SystemRequirements {
  /** Lowest glibc release the SWT natives load on, major part. */
  static final int REQUIRED_MAJOR = 2;

  /** Lowest glibc release the SWT natives load on, minor part. */
  static final int REQUIRED_MINOR = 34;

  /** Runs {@code getconf} and starts the dialog tools as processes, with no shell. */
  static final Commands SYSTEM = new SystemCommands();

  private static final long GETCONF_SECONDS = 5;

  private final Map<String, String> env;
  private final PrintStream err;
  private final Commands commands;

  /**
   * Creates the check.
   *
   * @param env the environment, read for {@code DISPLAY} and {@code WAYLAND_DISPLAY}
   * @param err where {@link #report} writes the message
   * @param commands runs {@code getconf} and the dialog tools
   */
  LinuxSystemRequirements(Map<String, String> env, PrintStream err, Commands commands) {
    this.env = env;
    this.err = err;
    this.commands = commands;
  }

  /**
   * A glibc release.
   *
   * @param major the major part
   * @param minor the minor part
   */
  record Release(int major, int minor) {}

  /** The external commands the check runs. */
  interface Commands {
    /**
     * Runs a command and waits a short time for it.
     *
     * @param command the program and its arguments
     * @return its standard output, or null when it cannot start, exits nonzero or times out
     */
    String output(List<String> command);

    /**
     * Starts a command without waiting for it.
     *
     * @param command the program and its arguments
     * @return false when the program cannot start, such as when it is not installed
     */
    boolean start(List<String> command);
  }

  /**
   * Checks the glibc release that {@code getconf GNU_LIBC_VERSION} prints. No output, or output
   * other than {@code glibc <major>.<minor>}, as on musl, passes.
   *
   * @return the message when glibc is older than 2.34, else null
   */
  @Override
  public String check() {
    Release version = parse(commands.output(List.of("getconf", "GNU_LIBC_VERSION")));
    if (version == null || !older(version)) {
      return null;
    }
    return message(version);
  }

  @Override
  public void report(String message) {
    err.println(message);
    if (!hasDisplay(env)) {
      return;
    }
    List<List<String>> dialogs =
        List.of(
            List.of("zenity", "--error", "--no-markup", "--title=QLogg", "--text=" + message),
            List.of("kdialog", "--title", "QLogg", "--error", kdialogText(message)),
            List.of("xmessage", "-center", message));
    for (List<String> dialog : dialogs) {
      if (commands.start(dialog)) {
        return;
      }
    }
  }

  /**
   * Returns the text that makes kdialog show a message as written: kdialog expands backslash
   * escapes, and Qt reads text that looks like markup as markup, so all of it is given as markup.
   */
  private static String kdialogText(String message) {
    String escaped =
        message
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\\", "\\\\");
    return "<qt>" + escaped + "</qt>";
  }

  /**
   * Parses {@code getconf GNU_LIBC_VERSION} output such as {@code glibc 2.31}.
   *
   * @param output the output, or null
   * @return the major and minor release, or null for any other text
   */
  static Release parse(String output) {
    if (output == null) {
      return null;
    }
    String text = output.trim();
    if (!text.startsWith("glibc ")) {
      return null;
    }
    text = text.substring("glibc ".length());
    int dot = text.indexOf('.');
    if (dot < 0) {
      return null;
    }
    int end = dot + 1;
    while (end < text.length() && Character.isDigit(text.charAt(end))) {
      end++;
    }
    String major = text.substring(0, dot);
    String minor = text.substring(dot + 1, end);
    if (!digits(major) || !digits(minor)) {
      return null;
    }
    return new Release(Integer.parseInt(major), Integer.parseInt(minor));
  }

  /**
   * Reports whether a release is older than glibc 2.34.
   *
   * @param version the major and minor release
   * @return true below 2.34
   */
  static boolean older(Release version) {
    if (version.major() != REQUIRED_MAJOR) {
      return version.major() < REQUIRED_MAJOR;
    }
    return version.minor() < REQUIRED_MINOR;
  }

  /**
   * Returns the message for a glibc older than 2.34.
   *
   * @param version the system's major and minor release
   * @return the message, without a line terminator
   */
  static String message(Release version) {
    return "QLogg needs glibc "
        + REQUIRED_MAJOR
        + "."
        + REQUIRED_MINOR
        + " or later (Ubuntu 22.04, Debian 12, RHEL 9 or newer). This system has glibc "
        + version.major()
        + "."
        + version.minor()
        + ".";
  }

  private static boolean hasDisplay(Map<String, String> env) {
    String x11 = env.get("DISPLAY");
    String wayland = env.get("WAYLAND_DISPLAY");
    return (x11 != null && !x11.isEmpty()) || (wayland != null && !wayland.isEmpty());
  }

  /** One to six ASCII digits, so the value fits an int. */
  private static boolean digits(String text) {
    if (text.isEmpty() || text.length() > 6) {
      return false;
    }
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c < '0' || c > '9') {
        return false;
      }
    }
    return true;
  }

  private static final class SystemCommands implements Commands {
    private static final File NULL_DEVICE = new File("/dev/null");

    @Override
    public String output(List<String> command) {
      Process process;
      try {
        process =
            new ProcessBuilder(command)
                .redirectInput(NULL_DEVICE)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
      } catch (IOException e) {
        return null;
      }
      try {
        if (!process.waitFor(GETCONF_SECONDS, TimeUnit.SECONDS)) {
          process.destroyForcibly();
          return null;
        }
        if (process.exitValue() != 0) {
          return null;
        }
        // The output is one short line, so it fits the pipe and the exit does not wait on a read.
        try (InputStream in = process.getInputStream()) {
          return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
      } catch (IOException e) {
        return null;
      } catch (InterruptedException e) {
        process.destroyForcibly();
        Thread.currentThread().interrupt();
        return null;
      }
    }

    @Override
    public boolean start(List<String> command) {
      try {
        new ProcessBuilder(command)
            .redirectInput(NULL_DEVICE)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start();
        return true;
      } catch (IOException e) {
        return false;
      }
    }
  }
}
