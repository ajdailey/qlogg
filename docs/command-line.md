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
| `1` | Command-line error: unknown option, bad value, `-s` with `-n`, `+line:N` without a file, unusable `--settings`; or the window or log could not be set up, with `qlogg: <reason>` on stderr |
| `2` | Java older than 21, an unsupported platform, not started from `qlogg.jar`, or the macOS main-thread relaunch failed |
| `3` | The SWT natives could not be prepared or the display could not start, for example without the GTK libraries |
| `4` | A Java `Error` on the UI thread, or more than 10 runtime exceptions there within 1 s, ended the run; the session is saved unless that quit failed too |

## Windows launchers

On Windows `qlogg` is `qlogg.exe`, or `qlogg.cmd` where Windows blocks the
`.exe`. `qlogg.exe` runs QLogg in its own process and exits with the statuses
above; a batch file that runs it waits until QLogg closes, unless the launch
hands its files to a running QLogg, and `start "" qlogg.exe` returns at once.
`qlogg.exe` copied out of its folder shows that it cannot find Java or
`<folder>\lib\qlogg.jar` and exits 1; run it from the QLogg folder or a
shortcut to it. `qlogg.cmd` exits 0 once Java starts. Both print `-h`, `-v`
and error messages only when the output is redirected or piped, as in
`qlogg.cmd -v | more`.
`qlogg.cmd` passes a file name dropped on it or typed after it as given,
including `&`, `^`, `%` and `!`, and runs nothing in it, so dropping files on it
is safe. A program that passes an unquoted `|`, `<` or `>` to `qlogg.cmd` has
it acted on by cmd.exe before the script runs; no file name holds one. Started
from a command prompt opened with `cmd /q`, `qlogg.cmd` cannot read its
arguments: it prints `qlogg.cmd could not read its arguments through "<file>".`
and starts nothing. A batch file that runs `call qlogg.cmd` keeps its echo
setting. A program reading `qlogg.cmd`'s output through a pipe reaches its end
once the QLogg window opens; QLogg's later output is discarded.

A file name with characters outside the Windows code page for non-Unicode
programs, such as a Japanese name on an English system:

| Launch | Result |
|---|---|
| Dropped on `qlogg.exe` or `qlogg.cmd`, or passed to either by a program or shortcut | Opens |
| Typed after `qlogg.exe` at a command prompt | Opens |
| Typed after `qlogg.cmd` at a command prompt | Opens under console code page 65001 (`chcp 65001`); under another code page, not opened, and a message names it with `?` in place of the characters |
| `java -jar qlogg.jar`, quoted | Not opened; a message names it with `?` in place of the characters |
| `java -jar qlogg.jar`, unquoted | Java reads `?` as a wildcard: no file named at that launch opens, and a message names the pattern |

A launch with that message does not restore the previous session unless `-s`
is given, and while QLogg runs it opens its own window beside the running one.
Neither launcher starts from a folder outside the code page (see [Known
issues](user-guide.md#known-issues)).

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

A later option wins, so on Linux the per-user file wins over the install
folder's. No launcher reads the file from the current directory. `qlogg.cmd`,
`java -jar` and the macOS app read no options file, and the `qlogg.l4j.ini` of
QLogg 0.1.0 is not read. On macOS QLogg keeps `-XX:MaxRAMPercentage=50`;
started from a terminal through `qlogg`, Java also reads the
`JAVA_TOOL_OPTIONS` variable, as in `JAVA_TOOL_OPTIONS=-Xmx8g qlogg`, and
prints `Picked up JAVA_TOOL_OPTIONS` on standard error. The Windows
uninstaller keeps a `qlogg.vmoptions` in the install folder; the `.deb` and
`.rpm` do not own the file, so removing the package leaves it.

The file is UTF-8, with or without a BOM. Each line holds one option, as
written: no quoting and no variable expansion. Spaces and tabs around a line
are dropped, and blank lines and lines starting with `#` are skipped. A file
holds at most 65,536 bytes, 4,096 bytes a line and 256 options. On Windows each
option must fit the code page for non-Unicode programs.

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

A file that cannot be read or is over the size limit stops the launch with
`QLogg cannot read <file>: <reason>.`; a line over a limit, or a malformed or
out-of-range value, with `QLogg cannot read <file>, line <n>: <reason>.`, for
example
`QLogg cannot read /opt/qlogg/qlogg.vmoptions, line 2: -Xmx64m is out of range: 128m to 15872m.`
`qlogg.exe` shows the message in a dialog and `bin/qlogg` prints it to
standard error; both exit 1. An option Java rejects stops `qlogg.exe` with
`QLogg could not start Java with the options in <file>.`, and `bin/qlogg`
with Java's own message.
