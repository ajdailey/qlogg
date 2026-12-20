package io.github.ajdailey.qlogg.app.cli;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Parses QLogg's command line, a superset of klogg's: {@code --opt value}, {@code --opt=value},
 * {@code -o value}, compacted flags ({@code -mf}, {@code -md2}), and {@code --} ending the options.
 * Options beyond klogg's are long-only, so no klogg short flag changes meaning. {@code +line:N}
 * sets the line for the next positional file only; after {@code --} an argument starting {@code
 * +line:} is a file name.
 *
 * <p>Paths are resolved against the working directory without touching the file system; the caller
 * validates them. A file argument holding {@code ?} or {@code *} that the file system refuses as a
 * path (Windows) is listed in {@link CommandLine#unpassed} rather than failing the parse, and a
 * pending {@code +line:N} is dropped with it: the Windows launchers deliver a name outside the ANSI
 * code page with {@code ?} in place of those characters.
 */
public final class CommandLineParser {
  private static final String LINE_PREFIX = "+line:";

  private final Path workingDirectory;

  /**
   * Creates a parser.
   *
   * @param workingDirectory resolves relative file and settings paths
   */
  public CommandLineParser(Path workingDirectory) {
    this.workingDirectory = workingDirectory;
  }

  /** The options; {@code value} marks one that takes a value. */
  private enum Option {
    HELP('h', "help", false),
    HELP_ALL('\0', "help-all", false),
    VERSION('v', "version", false),
    DEBUG('d', "debug", true),
    LOG('l', "log", false),
    MULTI('m', "multi", false),
    LOAD_SESSION('s', "load-session", false),
    NEW_SESSION('n', "new-session", false),
    FOLLOW('f', "follow", false),
    ROTATED('\0', "rotated", false),
    WINDOW_WIDTH('\0', "window-width", true),
    WINDOW_HEIGHT('\0', "window-height", true),
    WINDOW_X('\0', "window-x", true),
    WINDOW_Y('\0', "window-y", true),
    SETTINGS('\0', "settings", true);

    final char shortName;
    final String longName;
    final boolean value;

    Option(char shortName, String longName, boolean value) {
      this.shortName = shortName;
      this.longName = longName;
      this.value = value;
    }

    static Option byShort(char c) {
      for (Option option : values()) {
        if (option.shortName == c && c != '\0') {
          return option;
        }
      }
      return null;
    }

    static Option byLong(String name) {
      for (Option option : values()) {
        if (option.longName.equals(name)) {
          return option;
        }
      }
      return null;
    }
  }

  /** Mutable parse state. */
  private final class State {
    boolean help;
    boolean version;
    LogLevel level = LogLevel.WARN;
    boolean log;
    boolean multi;
    boolean load;
    boolean fresh;
    boolean follow;
    boolean rotated;
    Integer width;
    Integer height;
    Integer x;
    Integer y;
    Path settings;
    final List<FileRequest> files = new ArrayList<FileRequest>();
    final List<String> unpassed = new ArrayList<String>();

    void apply(Option option, String value) throws CommandLineException {
      switch (option) {
        case HELP, HELP_ALL -> help = true;
        case VERSION -> version = true;
        case DEBUG -> level = debugLevel(value);
        case LOG -> log = true;
        case MULTI -> multi = true;
        case LOAD_SESSION -> load = true;
        case NEW_SESSION -> fresh = true;
        case FOLLOW -> follow = true;
        case ROTATED -> rotated = true;
        case WINDOW_WIDTH -> width = size(option, value);
        case WINDOW_HEIGHT -> height = size(option, value);
        case WINDOW_X -> x = coordinate(option, value);
        case WINDOW_Y -> y = coordinate(option, value);
        case SETTINGS -> settings = path("--settings", value);
      }
    }
  }

  /**
   * Parses the arguments.
   *
   * @param args the command line, without the program name
   * @return the parsed command line
   * @throws CommandLineException on an unknown option, a missing or bad value, a {@code +line:N}
   *     with no file after it, or {@code -s} with {@code -n}
   */
  public CommandLine parse(String[] args) throws CommandLineException {
    State state = new State();
    boolean optionsEnded = false;
    long pendingLine = 0;
    int i = 0;
    while (i < args.length) {
      String arg = args[i];
      i++;
      if (!optionsEnded && arg.equals("--")) {
        optionsEnded = true;
      } else if (!optionsEnded && arg.startsWith("--")) {
        i = parseLong(state, arg, args, i);
      } else if (!optionsEnded && arg.startsWith("-") && arg.length() > 1) {
        i = parseShortGroup(state, arg, args, i);
      } else if (!optionsEnded && arg.startsWith(LINE_PREFIX)) {
        if (pendingLine != 0) {
          throw new CommandLineException(arg + ": the previous " + LINE_PREFIX + "N has no file");
        }
        pendingLine = line(arg);
      } else {
        if (wildcard(arg) && !validPath(arg)) {
          state.unpassed.add(arg);
        } else {
          state.files.add(new FileRequest(path(arg, arg), pendingLine));
        }
        pendingLine = 0;
      }
    }
    if (pendingLine != 0) {
      throw new CommandLineException(LINE_PREFIX + pendingLine + " must be followed by a file");
    }
    if (state.load && state.fresh) {
      throw new CommandLineException("--load-session and --new-session cannot be combined");
    }
    SessionMode session =
        state.load ? SessionMode.LOAD : state.fresh ? SessionMode.NEW : SessionMode.DEFAULT;
    List<FileRequest> files = state.files;
    if (state.rotated) {
      files = new ArrayList<FileRequest>();
      for (FileRequest file : state.files) {
        files.add(new FileRequest(file.path(), file.line(), true));
      }
    }
    StartupRequest request =
        new StartupRequest(
            files,
            state.follow,
            session,
            state.width,
            state.height,
            state.x,
            state.y,
            state.settings,
            state.multi);
    CommandLine.Action action =
        state.help
            ? CommandLine.Action.HELP
            : state.version ? CommandLine.Action.VERSION : CommandLine.Action.RUN;
    return new CommandLine(action, request, state.level, state.log, state.unpassed);
  }

  private int parseLong(State state, String arg, String[] args, int next)
      throws CommandLineException {
    int equals = arg.indexOf('=');
    String name = equals < 0 ? arg.substring(2) : arg.substring(2, equals);
    Option option = Option.byLong(name);
    if (option == null) {
      throw new CommandLineException("Unknown option --" + name);
    }
    if (!option.value) {
      if (equals >= 0) {
        throw new CommandLineException("--" + name + " takes no value");
      }
      state.apply(option, null);
      return next;
    }
    if (equals >= 0) {
      state.apply(option, arg.substring(equals + 1));
      return next;
    }
    if (next >= args.length) {
      throw new CommandLineException("--" + name + " needs a value");
    }
    state.apply(option, args[next]);
    return next + 1;
  }

  private int parseShortGroup(State state, String arg, String[] args, int next)
      throws CommandLineException {
    for (int j = 1; j < arg.length(); j++) {
      char c = arg.charAt(j);
      Option option = Option.byShort(c);
      if (option == null) {
        throw new CommandLineException("Unknown option -" + c);
      }
      if (!option.value) {
        state.apply(option, null);
        continue;
      }
      String rest = arg.substring(j + 1);
      if (!rest.isEmpty()) {
        state.apply(option, rest);
        return next;
      }
      if (next >= args.length) {
        throw new CommandLineException("-" + c + " needs a value");
      }
      state.apply(option, args[next]);
      return next + 1;
    }
    return next;
  }

  /**
   * Maps a {@code -d} value: klogg's numbers (0 WARN, 1 INFO, 2 DEBUG, 3 and above TRACE) or a
   * level name.
   */
  private static LogLevel debugLevel(String value) throws CommandLineException {
    switch (value.strip()) {
      case "error":
        return LogLevel.ERROR;
      case "warn":
        return LogLevel.WARN;
      case "info":
        return LogLevel.INFO;
      case "debug":
        return LogLevel.DEBUG;
      case "trace":
        return LogLevel.TRACE;
      default:
        break;
    }
    long number = number("-d", value);
    if (number < 0) {
      throw new CommandLineException("-d: level must not be negative: " + value);
    }
    if (number == 0) {
      return LogLevel.WARN;
    }
    if (number == 1) {
      return LogLevel.INFO;
    }
    return number == 2 ? LogLevel.DEBUG : LogLevel.TRACE;
  }

  private static Integer size(Option option, String value) throws CommandLineException {
    long number = number("--" + option.longName, value);
    if (number < 1 || number > Integer.MAX_VALUE) {
      throw new CommandLineException("--" + option.longName + " must be a positive pixel count");
    }
    return Integer.valueOf((int) number);
  }

  private static Integer coordinate(Option option, String value) throws CommandLineException {
    long number = number("--" + option.longName, value);
    if (number < Integer.MIN_VALUE || number > Integer.MAX_VALUE) {
      throw new CommandLineException("--" + option.longName + " is out of range");
    }
    return Integer.valueOf((int) number);
  }

  private static long line(String arg) throws CommandLineException {
    long number = number(LINE_PREFIX + "N", arg.substring(LINE_PREFIX.length()));
    if (number < 1) {
      throw new CommandLineException(LINE_PREFIX + "N needs a line number of 1 or more");
    }
    return number;
  }

  private static long number(String option, String value) throws CommandLineException {
    String text = value.strip();
    if (text.isEmpty() || text.length() > 19) {
      throw new CommandLineException(option + " needs a number");
    }
    try {
      return Long.parseLong(text);
    } catch (NumberFormatException e) {
      throw new CommandLineException(option + " needs a number");
    }
  }

  private static boolean wildcard(String value) {
    return value.indexOf('?') >= 0 || value.indexOf('*') >= 0;
  }

  private boolean validPath(String value) {
    try {
      workingDirectory.resolve(value);
      return true;
    } catch (InvalidPathException e) {
      return false;
    }
  }

  private Path path(String label, String value) throws CommandLineException {
    if (value.isEmpty() || value.indexOf('\0') >= 0) {
      throw new CommandLineException(label + " is not a valid path");
    }
    try {
      return workingDirectory.resolve(value);
    } catch (InvalidPathException e) {
      throw new CommandLineException(label + " is not a valid path");
    }
  }

  /**
   * Returns the usage text for {@code --help}.
   *
   * @return the text, lines separated by {@code \n}, ending with a line terminator
   */
  public static String usage() {
    return """
        Usage: qlogg [options] [[+line:N] file]...

          -h, --help               Print this help and exit
              --help-all           Print this help and exit
          -v, --version            Print the version and exit
          -d, --debug <level>      Log level: 1 info, 2 debug, 3 trace, or a level name
          -l, --log                Also write the log to a file
          -m, --multi              Open in a separate QLogg, not the running one
          -s, --load-session       Restore the previous session
          -n, --new-session        Do not restore the previous session
          -f, --follow             Follow the files given
              --rotated            Open each file with its rotated files as one tab
              --window-width <px>  Window width in pixels, without the frame
              --window-height <px> Window height in pixels, without the frame
              --window-x <px>      Window left edge in pixels
              --window-y <px>      Window top edge in pixels
              --settings <dir>     Settings folder
          +line:N                  Open the next file at line N
          --                       End of options; the remaining arguments are files
        """;
  }
}
