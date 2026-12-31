# Launchers

The Windows launchers `qlogg.exe` and `qlogg.cmd`, the JVM options file and
file names outside the ANSI code page. The launcher of each bundle is listed
under [Launchers](../README.md#launchers).

## qlogg.exe

`src/windows/launcher/qlogg.c` is compiled once per Windows target by the
pinned llvm-mingw (`dist.xml` target `exe`) and ships in that target's portable
zip and setup. `qlogg.rc` adds the icon, the version resource and
`qlogg.manifest` (`asInvoker`, the DPI awareness of Temurin's `javaw.exe`);
`jni.h` comes from the build JDK and `jni_md.h` from the launcher source.

- Java: `jvm.dll` of the first Java 21 or later of the exe's architecture in
  `runtime`, `%JAVA_HOME%`, then each `%PATH%` folder holding `javaw.exe`. A
  `jvm.dll` of another architecture fails to load, and
  `JNI_GetDefaultJavaVMInitArgs` rejects `JNI_VERSION_21` below Java 21.
  Java runs in the `qlogg.exe` process, so Task Manager shows `qlogg.exe`
  with QLogg's icon and description.
- JVM options: `--enable-native-access=ALL-UNNAMED -XX:MaxRAMPercentage=50
  -Xms64m -XX:GCTimeRatio=1` and `-Djava.class.path=<system
  directory>\qlogg-none.jar`, a missing file, so the application class loader
  never searches the current directory; then the [JVM options
  file](#jvm-options-file).
- Class loading: the bootstrap's `Main` loads through a `URLClassLoader` over
  `lib\qlogg.jar`, whose path reaches Java as UTF-16 with no 8.3 form; its
  parent is the platform class loader, and it is the thread's context class
  loader. `main` runs on the first thread. The exit status is Java's, or 1
  when `main` throws.
- Arguments: the C runtime's split of `GetCommandLineW`, passed as Java
  strings with no ANSI step and no wildcard expansion.
- Folder check: before it reads `qlogg.vmoptions` or looks for Java,
  `qlogg.exe` refuses a folder whose path does not convert to the system ANSI
  code page (`WideCharToMultiByte(CP_ACP, WC_NO_BEST_FIT_CHARS)` sets the
  used-default flag; ANSI code page 65001 passes). It shows `<folder> holds
  characters that Windows cannot represent in the system code page, and QLogg
  cannot start from such a folder. Move QLogg to a folder without those
  characters.`, writes the same line in UTF-8 to a redirected standard error,
  and exits 1. The text matches setup's `CheckCodePage`. Java 21 converts its
  paths to that code page: with `runtime` in the folder HotSpot exits with
  `Failed setting boot class path.`, and with Java elsewhere SWT's
  `System.load` fails on the path with `?`. 8.3 short names do not help:
  `javaw.exe -jar` through them stops with `A JNI error has occurred`, as CI's
  bundle check records.
- Errors, each a dialog and exit 1: no Java (`QLogg needs an <x64|ARM64> Java
  21 or later. None was found in the runtime folder beside qlogg.exe, in
  JAVA_HOME or on PATH.`), a missing jar (`QLogg cannot find <jar>.`) and a
  jar the bootstrap's `main` does not load from (`QLogg could not load
  <jar>.`), each naming the full path.
- A batch file that runs `qlogg.exe` waits until QLogg exits, unless the
  launch hands its files to a running instance; `start ""` returns at once.

## qlogg.cmd

`qlogg.cmd` runs `lib\qlogg.jar` with `runtime\bin\javaw.exe`, else
`%JAVA_HOME%\bin\javaw.exe`, else `javaw.exe` on `PATH`, with no version or
64-bit check, and with `--enable-native-access=ALL-UNNAMED
-XX:MaxRAMPercentage=50 -Xms64m -XX:GCTimeRatio=1`. Without Java it prints a
message, pauses and exits 1.

- Arguments: started as `cmd.exe /c ""<qlogg.cmd>" ..."` (Explorer, a
  shortcut, PowerShell, another program), it takes the arguments from
  `%cmdcmdline%` as the caller wrote them and ends that cmd.exe with `exit`,
  so a command after an unquoted `&` never runs. From a command prompt or a
  batch file it reads `%*` back from an echoed `rem` line through a file in
  `%TEMP%`; where that fails, as under `cmd /q`, it prints `qlogg.cmd could
  not read its arguments through "<file>".` and exits 1. The calling cmd.exe
  acts on an unquoted `|`, `<` or `>` before the script runs; no file name
  holds one.
- Hand-over: the script sets `QLOGG_CMDLINE` to the argument text through
  delayed expansion, which follows parsing, and starts Java with
  `-Dqlogg.launcher=cmd` and no arguments; the bootstrap splits the variable
  by the C runtime rules ([qlogg-bootstrap](../../qlogg-bootstrap/README.md)).
  Java reads the environment in UTF-16, so a name outside the ANSI code page
  arrives intact and the Java launcher expands no wildcard. At a prompt the
  read-back uses the console code page
  ([Names outside the ANSI code page](#names-outside-the-ansi-code-page)).
- Echo: every line starts with `@`, so a calling batch keeps its echo state,
  and the prompt path restores echo on after its read-back.
- Console: `start "" /b` returns at once and gives Java the console's output:
  `-v`, `-h` and errors print when it is redirected or piped, and not in an
  interactive console, as with `qlogg.exe`. Once its window opens QLogg
  closes both handles (`CmdStreams`), so a caller reading a pipe reaches its
  end while QLogg runs, provided the batch line that runs `qlogg.cmd` has no
  redirect. With any redirect on that line, such as `<nul >nul 2>&1`, `start`
  also hands Java the caller's pipe handles that cmd saved, which QLogg
  cannot close, so the pipe ends only when QLogg exits. A caller that needs
  the end while QLogg runs drops the redirect. A double-clicked `qlogg.cmd`
  leaves no console open. The script passes `-Dqlogg.terminal=false`, so a
  refused per-user settings folder, or SWT natives that cannot be prepared,
  also show in a message box, unless `CI` is set.

## JVM options file

`qlogg.exe` and, outside Darwin, `bin/qlogg` append the options of
`qlogg.vmoptions` to their own. File locations, format and bounds are in
[JVM options file](../../docs/command-line.md#jvm-options-file).

| | `qlogg.exe` | `bin/qlogg` |
|---|---|---|
| Files | `<exe folder>\qlogg.vmoptions` | `<home>/qlogg.vmoptions`, then `${XDG_CONFIG_HOME:-$HOME/.config}/qlogg/qlogg.vmoptions` (an `XDG_CONFIG_HOME` that is not absolute takes the default), skipped when `portable.txt` or `qlogg.conf` is in `<home>` or `<home>/bin`, as `SettingsLocation` marks portable mode |
| Parser | `vmoptions_parse` and `vmoptions_check` in `src/windows/launcher/vmoptions.c`, plain C11 with no Windows header; `read_vmoptions` in `qlogg.c` reads the file with `CreateFileW` and converts each option to the ANSI code page, in which HotSpot reads an option string (`WC_NO_BEST_FIT_CHARS`; a character outside it refuses the line) | Shell functions `read_vmoptions` and `vmoptions_memory`, builtins only; lengths are bytes under `LC_ALL=C`, which the script restores before Java starts; UTF-8 is not validated and an option passes as its bytes |
| Physical memory | `GlobalMemoryStatusEx` `ullTotalPhys` | `MemTotal` in `/proc/meminfo` |
| Fault | Dialog `QLogg cannot read <file>[, line <n>]: <reason>.`, exit 1, Java not loaded | The same text on stderr, exit 1, Java not started |
| Option Java rejects | `JNI_CreateJavaVM` fails: dialog `QLogg could not start Java with the options in <file>.`, exit 1 | Java's message and exit status |

The options are passed to `JNI_CreateJavaVM` or `exec` only after the whole of
each file is read and checked, so a fault passes none of them.
`JNI_CreateJavaVM` returns an error for an unknown option, a malformed size and
an out-of-range flag; an option HotSpot refuses after parsing ends the process
itself (`vm_exit_during_initialization`), with its message on stderr, exit 1
and no dialog. The jpackage launcher of `QLogg.app` ignores
`JDK_JAVA_OPTIONS`, so the macOS app reads no options file.

## Names outside the ANSI code page

`qlogg.exe` passes a name outside the ANSI code page to QLogg unchanged, and
so does `qlogg.cmd` unless the name is typed at a prompt under a console code
page other than 65001. The Java launcher (`java -jar`, `javaw -jar`) reads its
arguments in the ANSI code page. Explorer's drop and ShellExecute pass the long
name, unquoted unless it holds a space; "Open with" quotes it. The table is for
ANSI code page 1252, a CJK name and a fullwidth `a` (U+FF41); CI's bundle check
covers the `qlogg.exe` and `qlogg.cmd` columns.

| Launch | `qlogg.exe`, `qlogg.cmd` | `javaw -jar qlogg.jar` |
|---|---|---|
| Drop or ShellExecute, CJK | Opens the name | Java receives `??.txt` and expands it to every matching file; QLogg opens no file named at that launch and shows a message naming the pattern |
| Open with or quoted, CJK | Opens the name | Not opened; the message names `??.txt` |
| Any form, U+FF41 | Opens the name | Java receives `?.txt`, as in the CJK rows |
| Typed at a prompt under console code page 437, CJK | `qlogg.exe` opens the name; `qlogg.cmd` reads `%*` back in that code page, so QLogg receives `??.txt` and opens nothing (65001 opens it) | Not measured |
