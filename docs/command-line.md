# Command line

QLogg's launchers take the options, return the exit statuses and read the JVM
options file below; the [user guide](user-guide.md) covers the viewer.

## Options

```text
qlogg [options] [[+line:N] file]...
java -jar qlogg.jar [options] [[+line:N] file]...
```

The options and what each does are in the user guide's
[Command line](user-guide.md#command-line) table.

Options combine: `-mf`, `--opt=value`, `-d2`. A command-line error prints a
message to stderr.

```text
qlogg -f +line:120 app.log server.log
```

## Exit status

| Exit status | Meaning |
|---|---|
| `0` | Normal exit, `-h` or `-v`, or the files went to the running instance |
| `1` | Command-line error: unknown option, bad value, `-s` with `-n`, `+line:N` without a file, a `--settings` path that cannot be a directory; or the window or log could not be set up, with `qlogg: <reason>` on stderr |
| `2` | Java older than 21, an unsupported platform, not started from `qlogg.jar`, or the macOS main-thread relaunch failed |
| `3` | The SWT natives could not be prepared or the display could not start, for example without the GTK libraries |
| `4` | A Java `Error` other than an SWT error on the UI thread, or more than 10 runtime exceptions or SWT errors there within 1 s, ended the run; the session is saved unless that quit failed too, and the error goes to a crash file in `logs` ([Sessions](user-guide.md#sessions-recent-files-and-favorites)) |

## Windows launchers

On Windows `qlogg` is `qlogg.exe`, or `qlogg.cmd` where Windows blocks the
`.exe`. Both print `-h`, `-v` and error messages only when the output is
redirected or piped, as in `qlogg.cmd -v | more`.

`qlogg.exe`:

- Runs QLogg in its own process and exits with the statuses above.
- A batch file that runs it waits until QLogg closes, unless the launch hands
  its files to a running QLogg; `start "" qlogg.exe` returns at once.
- Copied out of its folder, it shows that it cannot find Java or
  `<folder>\lib\qlogg.jar` and exits 1; run it from the QLogg folder or a
  shortcut to it.

`qlogg.cmd`:

- Exits 0 once Java starts.
- Passes a file name dropped on it or typed after it as given, including `&`,
  `^`, `%` and `!`, and runs nothing in it.
- Started from a command prompt opened with `cmd /q`, it cannot read its
  arguments: it prints
  `qlogg.cmd could not read its arguments through "<file>".` and starts
  nothing.
- A batch file that runs `call qlogg.cmd` keeps its echo setting.
- A program reading its output through a pipe reaches the end once the QLogg
  window opens; QLogg's later output is discarded. When the batch line that
  runs `qlogg.cmd` has a redirect, such as `>nul`, the pipe ends only when
  QLogg exits. Remove the redirect to get the end while QLogg runs.

A file name with characters outside the Windows code page for non-Unicode
programs, such as a Japanese name on an English system:

| Launch | Result |
|---|---|
| Dropped on `qlogg.exe` or `qlogg.cmd`, or passed to either by a program or shortcut | Opens |
| Typed after `qlogg.exe` at a command prompt | Opens |
| Typed after `qlogg.cmd` at a command prompt | Opens under console code page 65001 (`chcp 65001`); under another code page, not opened, and a status bar notice names it with `?` in place of the characters |
| `java -jar qlogg.jar`, quoted | Not opened; a status bar notice names it with `?` in place of the characters |
| `java -jar qlogg.jar`, unquoted | Java reads `?` as a wildcard: no file named at that launch opens, and a status bar notice names the pattern |

- A launch with that notice does not restore the previous session unless
  `-s` is given, and while QLogg runs it opens its own window beside the
  running one.
- `qlogg.cmd` does not start from a folder whose path holds `;`.
- Neither launcher starts from a folder outside the code page (see
  [Known issues](user-guide.md#known-issues)).

## JVM options file

The launchers set the maximum heap to half of the physical memory.
`qlogg.exe` and, on Linux, `bin/qlogg` pass the options in `qlogg.vmoptions`
to Java after their own (`--enable-native-access=ALL-UNNAMED
-XX:MaxRAMPercentage=50 -Xms64m -XX:GCTimeRatio=1`), so an `-Xmx` there sets
the maximum heap:

```text
# Maximum heap for large searches
-Xmx8g
```

| Launcher | Files read, in order |
|---|---|
| `qlogg.exe` | `qlogg.vmoptions` beside `qlogg.exe` |
| `bin/qlogg` on Linux | `qlogg.vmoptions` in the install folder, the parent of `bin` (`/opt/qlogg/qlogg.vmoptions` for the `.deb` and `.rpm`); then `$XDG_CONFIG_HOME/qlogg/qlogg.vmoptions`, by default `~/.config/qlogg/qlogg.vmoptions`, except in a portable folder |

- A later option wins, so on Linux the per-user file wins over the install
  folder's.
- No launcher reads the file from the current directory.
- `qlogg.cmd`, `java -jar` and the macOS app read no options file, and the
  `qlogg.l4j.ini` of QLogg 0.1.0 is not read.
- On macOS QLogg keeps `-XX:MaxRAMPercentage=50`. Started from a terminal
  through `qlogg`, Java also reads the `JAVA_TOOL_OPTIONS` variable, as in
  `JAVA_TOOL_OPTIONS=-Xmx8g qlogg`, and prints `Picked up JAVA_TOOL_OPTIONS`
  on standard error.
- The Windows uninstaller keeps a `qlogg.vmoptions` in the install folder; the
  `.deb` and `.rpm` do not own the file, so removing the package leaves it.

File format:

- UTF-8, with or without a BOM.
- One option per line, as written: no quoting and no variable expansion.
- Spaces and tabs around a line are dropped; blank lines and lines starting
  with `#` are skipped.
- At most 65,536 bytes, 4,096 bytes a line and 256 options.
- On Windows each option must fit the code page for non-Unicode programs.

The memory options are checked before Java starts, and a value out of range is
refused, not adjusted:

| Option | Value | Allowed |
|---|---|---|
| `-Xmx` | Digits with an optional `k`, `m`, `g` or `t`, either case | 128m to the physical memory |
| `-Xms` | The same | At most the physical memory, and the last one at most the maximum heap: the last `-Xmx`, else the last `-XX:MaxRAMPercentage`, else 50% of the physical memory |
| `-XX:MaxDirectMemorySize=` | The same | At most the physical memory |
| `-XX:MaxRAMPercentage=`, `-XX:InitialRAMPercentage=` | Digits with an optional fraction | 1 to 90 |

The physical memory is what Windows reports, or `MemTotal` in `/proc/meminfo`
on Linux; both are slightly below the installed amount. When it cannot be read,
the bounds that use it are dropped.

Errors stop the launch:

| Cause | Message |
|---|---|
| The file cannot be read or is over the size limit | `QLogg cannot read <file>: <reason>.` |
| A line over a limit, or a malformed or out-of-range value | `QLogg cannot read <file>, line <n>: <reason>.` |
| Java rejects an option | `qlogg.exe`: `QLogg could not start Java with the options in <file>.`; `bin/qlogg`: Java's own message |

For example
`QLogg cannot read /opt/qlogg/qlogg.vmoptions, line 2: -Xmx64m is out of range: 128m to 15872m.`
For the first two, `qlogg.exe` shows the message in a dialog and `bin/qlogg`
prints it to standard error; both exit 1.
