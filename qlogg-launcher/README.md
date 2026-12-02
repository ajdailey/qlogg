# qlogg-launcher

Composes the application: parses the command line, configures logging and the
platform, then runs the SWT event loop. It is the only module that configures
java.util.logging (through `slf4j-jdk14`), and its test class path sees every
module except the bootstrap, so it holds the architecture rules.

## Map

| Class | Role |
|---|---|
| `Main` | Entry point; installs logging, calls `Launcher.run`, exits on a nonzero status |
| `Launcher` | Settings directory, platform setup, single-instance handoff, debug log file |
| `PlatformSetup` | `user.home` and the WebView2 data folder |
| `Gui` | Composition and the event loop on the UI thread |
| `ShutdownHook` | Quit on SIGTERM, logoff or a parent ending the process |
| `UiFailures` | The Display's runtime-exception and error handlers |
| `LogConfigurator`, `StderrHandler`, `RecentHandler`, `FileRelayHandler`, `LogFileHandler`, `LineFormatter`, `RetainingLogManager` | Logging |
| `FileLog` | The debug log file (`LogFiles`) and pruning |
| `UnopenedNames` | Command-line names a launch does not open, and the message |
| `CmdStreams` | Closes standard output and error under `qlogg.cmd` |

## Exit status

`Launcher.run` returns the exit status; the user-facing table, with status 2
from the bootstrap, is [Exit status](../docs/command-line.md#exit-status).

| Status | Cause |
|---|---|
| 0 | Help, version, a launch handed to the running instance, or the last window closed |
| 1 | Bad command line, a `--settings` path that cannot be a directory, or an `IOException` out of the log or GUI setup |
| 3 | SWT failed to start: its natives failed to load (`LinkageError`) or `SWTError`, from `Display` class initialization or `new Display()`; typically no loadable GTK |
| 4 | `UiFailures` quit the application |

`Main` calls `System.exit` only for a nonzero status. After a normal close
`main` returns and the JVM exits on its own.

## Before the Display

`Launcher` resolves the settings directory (`SettingsLocation.fromSystem`) and
loads `qlogg.conf`, `positions.conf`, and `qlogg_session.conf` when the session
is restored: with `-s`, or with neither `-s` nor `-n`, no file given, no name
left unopened (`UnopenedNames`) and `session.loadLast` on.

`PlatformSetup` then sets, from `OsTraits.current()`:

| Property | When | Value | Why |
|---|---|---|---|
| `user.home` | Explicit and portable mode, Linux | The settings directory | GTK SWT writes `.swt/trims.prefs` there |
| `org.eclipse.swt.browser.EdgeDataDir` | Windows, every mode | `<settings>/cache/webview2` | The user guide's WebView2 browser keeps its data in the settings directory |

### Single-instance handoff

Without `-m`, `Launcher` runs the handoff (`app.ipc`). It creates the settings
directory owner-only if missing. `InstanceServer.claim` either makes this
launch the primary, or `InstanceClient.handOff` sends the files, `-f` and
`+line:N` to the primary and `run` returns 0. The primary may still be
starting; the client then waits for its first window, up to 35 s.

Before `InstanceClient.handOff` the launch calls `ForegroundRights.grantAny`
(`OsTraits.foregroundRights`). On Windows only the foreground process, or one
it permits, brings a window to the front, and a launch from Explorer's Open
With holds that right while the primary does not: without the grant, the
primary's raise only flashes its taskbar button. `WindowsForegroundRights`
calls `AllowSetForegroundWindow(ASFW_ANY)`; a failure is logged at debug and
the handoff goes ahead. Verified in QCaret on Windows 11 (Open With raised the
running window with the grant and flashed its taskbar button without it);
unverified in QLogg.

A handing launch without file arguments first calls `OpenDocuments.await`
(`qlogg-ui-swt`) through the `LaunchDocuments` seam (`CocoaLaunchDocuments`,
`NativeLaunchDocuments` elsewhere). On cocoa, Finder Open With can start a
second copy of the bundle with no arguments and send the file as
`SWT.OpenDocument` once a Display exists, so `await` creates the Display and dispatches events until
files arrive and 200 ms pass with no further one, or 1 s passes with none, and
the launch hands off what came, possibly nothing. Elsewhere `await` returns no
files at once. The bounds are unmeasured.

After a failed handoff `Launcher.awaitSuccessor` polls for up to 2 s, so when a
primary quits or dies one launch becomes the primary and the others hand over to
it:

| Poll result | Launch |
|---|---|
| `InstanceServer.claim` succeeds | Primary |
| A different endpoint appears | Hands off again, at most 3 attempts in all |
| Neither within the 2 s | One WARN, then `Handoff.ALONE`: its own window, as with `-m` |

A `HandoffConfigurationException` (user name, `USERPROFILE` or profile ACL
check) skips the poll: one WARN, then `Handoff.ALONE` at once.

An endpoint file another account could have written (`EndpointFile`) is
waited on for 2 s and polled for 2 s more, so the launch opens its own window
after 4 s. A failed claim or settings directory logs one WARN and runs `ALONE`
at once. A launch that stays opens the debug log file when `-l` or `log.file`
asks for it.

### Names a launch does not open

On Windows the Java launcher hands a name outside the ANSI code page over with
`?` in place of those characters, and expands an unquoted argument holding `*`
or `?` into the files it matches before `main` runs. `Main` compares the
arguments with `sun.java.command`, which holds them unexpanded
(`WildcardExpansion`); after an expansion `UnopenedNames` drops every file of
the launch, since an expanded name can be another file. A file argument holding
`?` or `*` that is not a valid path is left out by the parser
(`CommandLine.unpassed`). Either way the launch restores the session only with
`-s` (`SessionMode.NEW` replaces the default), `Launcher` logs the message at
INFO, and the first window shows it in a dialog after the command line's files
are requested. Such a launch never hands off: with a primary running it runs
`ALONE`, so the message shows in its own window. `qlogg.cmd` passes the
arguments through the environment, where neither applies (`qlogg-bootstrap`).

Under `qlogg.cmd` `CmdStreams` closes standard output and error once the first
window is open, so a caller reading them through a pipe reaches the end;
`-v`, `-h` and command-line errors print before that.

## Gui

`Gui` runs on the calling thread, which becomes the UI thread. In order, it:

1. Creates `Workers` and starts the primary's `InstanceServer` on them, so
   handoffs are accepted before the Display exists.
2. Creates the `MemoryBudget` from `Runtime.maxMemory()` and the document
   services: an `Indexer` with default settings, a `BlockCache` of 64 KiB
   blocks holding the `BLOCK_CACHE` share up to 64 MiB, and
   `encoding.default` as the fallback charset, and the primary server's held
   lock (null without one).
3. Resolves `ui.theme` before the first Shell. `SwtThemeService.open` starts
   the platform's `ThemeFollow` (`GtkThemeFollow`, `Win32ThemeFollow`,
   `CocoaThemeFollow`): GTK sets the native theme for light and dark and
   leaves system to the OS; win32 sets it for every mode, and a later change
   rebuilds each main window, so `SwtThemeService.setWindows` receives the
   `WindowViews` that wraps every window in a `MainWindowSlot`; cocoa pins the
   application appearance to the resolved side, and menus follow the system
   appearance.
4. Loads the default time zone's rules on a `qlogg-lifecycle-` worker, so the
   first open does not read the JDK time-zone data on the UI thread.
5. Creates the dispatcher and the `WindowSet` with `LogConfigurator.RECENT` and
   the `FileLog`, and connects the macOS application menu (`AppMenu.hook`, a
   no-op elsewhere).
6. Creates the first window with the default `Keymap`, the user's overrides and
   its `ApplicationController`. It places the window (the `--window-*`
   options, else the remembered bounds), maximizes it when it was maximized and
   no `--window-*` option is given, opens it, and logs `Main window open:
   client area <w>x<h>, location <x>,<y>` at INFO.
7. Restores the session: the first window takes `window.0`'s tabs and each
   further session window opens a window with its own. Then the command-line
   files open in the first window on workers, a tab each, following with `-f`.
   When `qlogg_error.flag` exists, the session's tabs and windows are skipped
   (see [UI-thread failures](#ui-thread-failures)).
8. Runs the event loop (`Gui.loop`) until every window is disposed, or until
   a quit `UiFailures` ran throws, then disposes the Display and returns.

The instance saves the tab list only when it restored the session without
`-m`. New Window goes through the set's `Factory` in `Gui`: a window at the
remembered size, placed by the window system. A window's close button closes
that window (`closeWindow`); the last one quits.

### Handed files

A primary's `InstanceServer` holds handed files until the first window is open
and the command-line files are on their way; then `deliverTo` releases them in
arrival order. Its receiver answers `ERR` once quit has begun and otherwise
posts `WindowSet.openHandoff`.

Quit closes the server first on its lifecycle worker. `Gui` closes it on exit
before `Workers.close`, including an exit before the first window (SWT failed
to load), so held launches get `ERR` and go to a successor or their own
windows (`awaitSuccessor`).

### Shutdown hook

`Gui` registers a JVM shutdown hook (`ShutdownHook`, thread `qlogg-shutdown`
from `Workers.shutdownHook`) and removes it when the event loop ends. On
SIGTERM, logoff or a parent ending the process, the hook posts `WindowSet.quit`
through the dispatcher and waits up to 3 s for the quit's finish listener. On
timeout it logs the surviving `qlogg-` threads at WARN. It then closes the
handoff listener, which deletes the endpoint file.

### UI-thread failures

`Gui` sets `UiFailures` as the Display's runtime-exception and error handlers,
which SWT calls for a failure of a listener, `asyncExec` or timer task. Each
failure is logged at ERROR with its stack, so the recent-log warning marker
shows, and the event loop continues. More than 10 runtime exceptions within
1 s, or any `Error`, writes `qlogg_error.flag` in the settings directory
(`ErrorExitMarker`), runs `WindowSet.quit` once, which saves the session, and
`Gui.run` returns status 4. No dialog is shown. The marker write runs on the UI
thread without SWT, because a dialog or a worker may not run after an `Error`.

`Gui.loop` also catches a runtime exception or `Error` that leaves
`readAndDispatch` and passes it to `UiFailures`, which counts it the same way.
When the quit `UiFailures` runs throws, `UiFailures` logs it at ERROR and the
loop ends at once with status 4: the marker is written and the session is not
saved. `Gui.run` then closes the workers within their bound and disposes the
Display, which disposes the windows left open, and `Main` exits with
`System.exit`.

`Gui.run` reads the marker before the Display opens:

| Launch | Session tabs | Notice, when the marker is empty | Marker afterwards |
|---|---|---|---|
| Restores the session, without `-m` | Skipped | `NOTICE_ERROR_EXIT` | Deleted |
| Restores the session, with `-m` | Skipped | `NOTICE_ERROR_EXIT` | `noticeShown` |
| Does not restore (files given, or `-n`) | Not loaded | `NOTICE_ERROR_EXIT_LOG`, which claims no skipped tabs | `noticeShown` |

A marker holding `noticeShown` shows no notice. A launch that skips the tabs
loads no `qlogg_session.conf`: no tabs, further windows, Always on Top or
dropped-comment notice. It opens the command-line files and owns the session
as a restoring launch does, so its quit replaces the saved tabs. Settings,
window geometry and per-file positions in `qlogg.conf` and `positions.conf`
load as usual, so a file the user opens again returns to its position. The
runtime-exception burst writes the marker too: a restored tab that throws on
each paint repeats the quit as an `Error` does.

### Event loop watchdog

When QLogg's loggers take DEBUG at start (`-d 2` and above, or the debug log
file attached by `-l` or `log.file`), `Gui` starts an `EventLoopWatchdog`
(`qlogg-app`) on a `qlogg-watchdog-` thread. Turning on Help > Debug Log File
later does not start it. It posts a probe through the dispatcher every 250 ms
and logs a WARN with the UI thread's stack when one waits over 100 ms, then an
INFO with the whole delay. It never interrupts the UI thread.

## Logging

SLF4J logs through `slf4j-jdk14` to java.util.logging (JUL). `Main` calls
`LogConfigurator.install` before any class logs. It sets
`java.util.logging.manager` to `RetainingLogManager` unless the property is
set, then calls `LogManager.reset()`, which drops what the JDK read from
`$JAVA_HOME/conf/logging.properties` or a `java.util.logging.config.*`
property, and attaches the root handlers:

| Handler | Level | Destination |
|---|---|---|
| `StderrHandler` | `-d`, WARN when absent | Standard error |
| `RecentHandler` | INFO, or `-d` when finer | `LogConfigurator.RECENT` (`RecentLog`); WARN and ERROR lines count as warnings |
| `FileRelayHandler` | DEBUG, or `-d` when finer | The `LogFileHandler` `FileLog` attaches: `<settings>/logs/qlogg.log`; `qlogg-<pid>.log` in a process without the handoff lock |

`-d` maps to JUL as slf4j-jdk14 maps the SLF4J levels: `error` SEVERE, `warn`
WARNING, `info` INFO, `debug` FINE, `trace` FINEST. The
`io.github.ajdailey.qlogg` logger takes the finest handler level. Every other
logger, including the JDK's own, stays at INFO, so `-d` and the file do not
turn on JDK debug output.

`RetainingLogManager` ignores `reset()` once configured. The JDK's logging
shutdown hook calls `reset()`, which would remove the handlers while
`ShutdownHook` still logs its forced-exit WARN.

The uncaught exception handler logs the throwable with its stack trace.

### Line format

Every handler formats with `LineFormatter` and publishes on the logging
thread: `2026-11-04 12:00:00,123 WARN  [thread] i.g.a.q.l.Launcher -
message`, then the stack trace when there is one. The logger name is cut to 20
characters by shortening packages from the left. CR, LF, NEL, U+2028 and
U+2029 in the message become `_`, a backstop behind `LogText.oneLine` at the
call sites.

### Log file

`LogFileHandler` writes each line with one unbuffered write, so a crash loses
no line and a slow disk holds the thread that logs. It writes no lock file. The
`logs` folder is created owner-only, and on POSIX the file `rw-------`.

From the command-line parse until the attach, `Launcher` holds the file's
records (`LogConfigurator.holdForFile`): `FileRelayHandler` keeps each one,
formatted, at the file's level, up to 1,048,576 characters, and counts the
records past that. The attach writes the kept records first, then one WARN
with the dropped count, so a WARN logged before the file opens, such as a
refused handoff, is in the file once. A launch that hands off, opens no file or
fails to open it discards the kept records and writes no file. The hold does
not change stderr or Show Log.

| Event | Action |
|---|---|
| A write would take `qlogg.log` past 10 MiB | Moves the file to `qlogg.log.1` and starts a new one |
| The move fails | Reopens `qlogg.log` and keeps appending; the move is tried again once the file has grown another 10 MiB, or at the next start. The first failure after a successful move logs a WARN |
| A write or open fails | Detaches the file and logs an ERROR |

### Pruning

A primary instance started with the file attached runs `FileLog.prune` on a
`qlogg-lifecycle-` worker. It deletes each regular file in `logs` named
`qlogg-<pid>.log` (the name `FileLog.fileName` gives a process without the
lock), or its rolled `qlogg-<pid>.log.1`, that was modified more than 7 days
ago and whose process is not running (`ProcessHandle.of`). Both checks protect
a live instance's file: its process runs, and its writes keep it young.
`qlogg.log` and other names are never deleted.

## Architecture rules

`ArchitectureTest` holds QLogg's ArchUnit rules for every class except the
bootstrap; each rule, its reason and its fixture test are in
[Architecture rules](docs/architecture-rules.md).

## Testing

What each test class covers is in [TESTING.md](TESTING.md).
