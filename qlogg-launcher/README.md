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
| `SettingsFolderCheck` | The settings folder check at launch: exit 1 for a refused per-user folder, its reason on standard error and in the `StartNotice`; one WARN and `SafePaths.acceptUntrusted` for a refused portable or `--settings` folder or a refused parent folder (`ParentFolderException`) of any folder |
| `HandoffDocuments` | Files a launch that names none receives as open-document events |
| `PlatformSetup` | `user.home` and the WebView2 data folder, and whether the user guide may use the embedded browser |
| `Gui` | Composition and the event loop on the UI thread |
| `ShutdownHook` | Quit on SIGTERM, logoff or a parent ending the process |
| `UiFailures`, `GuideFailures`, `CrashLog`, `ExitNotice` | The Display's runtime-exception and error handlers, the guide-window fallback on a browser failure, the crash file, the exit message box |
| `LogConfigurator`, `StderrHandler`, `RecentHandler`, `FileRelayHandler`, `LogFileHandler`, `LineFormatter`, `RetainingLogManager` | Logging |
| `FileLog` | The debug log file (`LogFiles`) and pruning |
| `UnopenedNames` | Command-line names a launch does not open, and the message |
| `CmdStreams` | Closes standard output and error under `qlogg.cmd` |
| `StartNotice`, `DesktopStartNotice` | A refused per-user settings folder in `ErrorExitBox` on a Display of its own, before `Gui`; skipped from a terminal or under CI (`LaunchTerminal`), and when the Display cannot start |

## Exit status

`Launcher.run` returns the exit status; the user-facing table, with the
bootstrap's statuses, is [Exit status](../docs/command-line.md#exit-status).

| Status | Cause |
|---|---|
| 0 | Help, version, a launch handed to the running instance, or the last window closed |
| 1 | Bad command line, a `--settings` path that cannot be a directory, a per-user settings folder another account owns or can write (`SettingsFolderCheck`, also shown by `DesktopStartNotice`; a portable or `--settings` folder, or a folder of any kind under a refused parent folder or link, logs one WARN and starts), or an `IOException` out of the log or GUI setup |
| 3 | SWT failed to start: its natives failed to load (`LinkageError`) or `SWTError`, from `Display` class initialization or `new Display()`; typically no loadable GTK |
| 4 | `UiFailures` quit the application ([UI-thread failures](#ui-thread-failures)) |

`Main` calls `System.exit` only for a nonzero status, which arises before the
Display exists or, for 4, after the quit. After a normal close `main` returns
and the JVM exits on its own.

## Before the Display

`Launcher` resolves the settings directory (`SettingsLocation.fromSystem`) and
loads `qlogg.conf`. Before the load, `PlatformSetup` sets, from
`OsTraits.current()`:

| Property | When | Value | Why |
|---|---|---|---|
| `user.home` | Explicit and portable mode, Linux | The settings directory | GTK SWT writes `.swt/trims.prefs` there |
| `org.eclipse.swt.browser.EdgeDataDir` | Windows, every mode | `<settings>/cache/webview2`, created and granted to the user | The user guide's WebView2 browser keeps its data in the settings directory |

When the grant deletes the folder's contents, `PlatformSetup.apply` logs one
INFO line. When the folder cannot be created or granted, it logs a WARN
and returns false; `Launcher` passes that to `Gui.withBrowserData`, and Help >
User Guide opens the guide outside the embedded browser without creating a
`Browser`.

### Single-instance handoff

Without `-m`, `Launcher` runs the handoff
([single instance](../qlogg-app/docs/single-instance.md)). It creates the
settings directory owner-only if missing. `InstanceServer.claim` either makes
this launch the primary, or `InstanceClient.handOff` sends the launch to the
primary and `run` returns 0, before `-l` attaches a log file. The primary may
still be starting; the client then waits for its first window, up to 35 s. A
failed claim or settings directory logs one WARN and runs `ALONE` at once.

Before `InstanceClient.handOff` the launch calls `ForegroundRights.grantAny`
(`OsTraits.foregroundRights`). On Windows only the foreground process, or one
it permits, brings a window to the front, and a launch from Explorer's Open
With holds that right while the primary does not: without the grant, the
primary's raise only flashes its taskbar button. `WindowsForegroundRights`
calls `AllowSetForegroundWindow(ASFW_ANY)`; a failure is logged at debug and
the handoff goes ahead (measured in QCaret on Windows 11; unverified in QLogg).

A handing launch that names no file first calls `LaunchDocuments.await`
through `HandoffDocuments.beforeHandoff` and `OpenDocuments.await`
(`qlogg-ui-swt`); `Launcher.withDocumentEvents` replaces the events in tests.
The default, `HandoffDocuments.PLATFORM`, reads `LaunchDocuments.PLATFORM` at
the first wait. A launch that prints help or version, exits on a usage error
or claims the lock does not initialize `PlatformTraits` there, so SWT's GTK
library loads after `PlatformSetup`. On cocoa
(`CocoaLaunchDocuments`) Finder Open With can start a second copy of the bundle
with no arguments and send the files as `SWT.OpenDocument` once a Display
exists, so the wait creates a Display without a window, dispatches events until
200 ms pass after the last file or 1 s passes with none, disposes the Display,
and the launch hands off what came, possibly nothing. Those files also open in
an `ALONE` or new-primary window. `NativeLaunchDocuments` returns none at once
without a Display. The bounds are unmeasured on a Mac.

After a failed handoff `Launcher.awaitSuccessor` polls every 50 ms, so when a
primary quits or dies one launch becomes the primary and the others hand over to
it. It compares against the endpoint the failed handoff used
(`HandoffFailedException.endpointId`):

| Poll result | Launch |
|---|---|
| `InstanceServer.claim` succeeds | Primary: restores and saves as any primary |
| `claim` throws | Logged at debug, tried again at the next poll: on Windows another launch's read can hold the endpoint file the claim deletes |
| A different endpoint appears | Hands off again, at most 3 attempts in all |
| Neither, with an endpoint file present, for 2 s (`ENDPOINT_WAIT`), and the poll reads as the one before | One WARN, then `Handoff.ALONE`: its own window |
| Neither, with no endpoint file, for 10 s (`SUCCESSOR_WAIT`), and the poll reads as the one before | The same; the longer bound covers a successor that holds the lock but has not written its endpoint |

A poll reads the endpoint, then checks whether a file is present. A successor
can delete the failed endpoint and write its own between the two, which reads as
no endpoint with a file present; requiring two polls that read the same keeps
that poll from ending the wait on the 2 s bound.

A `HandoffConfigurationException` (user name, `USERPROFILE` or profile ACL
check) skips the poll: one WARN, then `Handoff.ALONE` at once. An `ALONE`
window restores and saves the session and window placement only when it takes
the session lock ([Gui](#gui) step 2).

An endpoint file another account could have written (`EndpointFile`) is
waited on for 2 s and polled for 2 s more, so the launch opens its own window
after 4 s. A primary that never answers costs a launch 37 s before its window.
`-d` and `-l` of a launch that hands off apply to that process only. A launch
that does not hand off opens the debug log file when `-l` or `log.file` asks
for it.

### Names a launch does not open

On Windows the Java launcher hands a name outside the ANSI code page over with
`?` in place of those characters, and expands an unquoted argument holding `*`
or `?` into the files it matches before `main` runs. `Main` compares the
arguments with `sun.java.command`, which holds them unexpanded
(`WildcardExpansion`); after an expansion `UnopenedNames` drops every file of
the launch, since an expanded name can be another file. A file argument holding
`?` or `*` that is not a valid path is left out by the parser
(`CommandLine.unpassed`). Either way the launch restores the session only with
`-s` (`SessionMode.NEW` replaces the default), and the first window logs the
message at WARN and shows it in a status bar notice after the command line's
files are requested. Such a launch never hands off: with a primary running it
runs `ALONE`, so the message shows in its own window. `qlogg.cmd` passes the
arguments through the environment, where neither applies (`qlogg-bootstrap`).

Under `qlogg.cmd` `CmdStreams` closes standard output and error once the first
window is open, so a caller reading them through a pipe reaches the end;
`-v`, `-h` and command-line errors print before that. A redirect on the
caller's batch line keeps the pipe open until QLogg exits
([Launchers](../qlogg-dist/docs/launchers.md)).

## Gui

`Gui` runs on the calling thread, which becomes the UI thread. In order, it:

1. Creates `Workers` and starts the primary's `InstanceServer` on them, so
   handoffs are accepted before the Display exists.
2. Without `-m`, takes `SessionLock` on `qlogg_session.lock`, waiting up to 1 s,
   and holds it until the quit has saved the session. A launch that does not get
   it restores no session and saves neither the session nor its window
   placement; a lock file that cannot be created or locked logs a WARN and
   leaves the launch restoring. Then loads `positions.conf`, the view color
   schemes and, when the session is restored, `qlogg_session.conf`, and reads
   the error-exit marker. The session is restored with `-s`, or with neither
   `-s` nor `-n`, no file given, no name left unopened (`UnopenedNames`) and
   `session.loadLast` on.
3. Sets the app name and creates the Display.
4. Creates the `MemoryBudget` from `Runtime.maxMemory()` and the document
   services: an `Indexer` with default settings, a `BlockCache` of 64 KiB
   blocks holding the `BLOCK_CACHE` share up to 64 MiB, and
   `encoding.default` as the fallback charset, and the held instance and session
   locks (`SafePaths.HeldLock.both`, null without either).
5. Resolves `ui.theme` before the first Shell. `SwtThemeService.open` starts
   the platform's `ThemeFollow` (`GtkThemeFollow`, `Win32ThemeFollow`,
   `CocoaThemeFollow`): GTK sets the native theme for light and dark and
   leaves system to the OS; win32 sets it for every mode, and a later change
   rebuilds each main window, so `SwtThemeService.setWindows` receives the
   `WindowViews` that wraps every window in a `MainWindowSlot`; cocoa pins the
   application appearance to the resolved side, and menus follow the system
   appearance.
6. Loads the default time zone's rules on a `qlogg-lifecycle-` worker, so the
   first open does not read the JDK time-zone data on the UI thread.
7. Creates the dispatcher and the `WindowSet` with `LogConfigurator.RECENT` and
   the `FileLog`, and connects the macOS application menu (`AppMenu.hook`, a
   no-op elsewhere).
8. Creates the first window with the default `Keymap`, the user's overrides and
   its `ApplicationController`. It places the window from the `--window-*`
   options, else the restored session's first window, else the `window.*`
   bounds of `qlogg.conf`, maximizes it when it was maximized and no
   `--window-*` option is given, opens it, and logs `Main window open: client
   area <w>x<h>, location <x>,<y>` at INFO.
9. Restores the session: the first window takes `window.0`'s tabs and each
   further session window opens a window with its own. Then the command-line
   files open in the first window on workers, a tab each, following with `-f`.
   When `qlogg_error.flag` exists, the session's tabs and windows are skipped
   (see [UI-thread failures](#ui-thread-failures)).
10. Runs the event loop (`Gui.loop`) until every window is disposed, or until
    a quit `UiFailures` ran throws. After a `UiFailures` quit that did not
    throw it shows the exit message box. Then
    `MainWindow.awaitClosedBrowsers` waits for closed guide browsers to finish
    their first page, at most 60 s
    ([Browser lifetime](../qlogg-ui-swt/docs/dialogs.md#browser-lifetime)),
    and it disposes the Display and returns.

The instance saves the tab list only when it holds the session lock and
restored the session; `-m` never takes the lock. New Window goes through the
set's `Factory` in `Gui`: a window at the remembered size, placed by the window
system. A window's close button closes that window (`closeWindow`); the last
one quits.

A window close and Exit record the placement unless the run was given `-m` or
runs without the session lock (`rememberNoWindow`); a first window a
`--window-*` option placed records the bounds it started from
(`keepPlacement`), so a command-line placement applies to that run only.

### Handed files

On the primary, `InstanceServer` holds handed launches until the first window is
open and the command-line files are on their way; then `deliverTo` releases them
in arrival order to `WindowSet.receiveHandoff` on the UI thread. Handed
launches arriving within 200 ms of each other open as one request
([qlogg-app](../qlogg-app/docs/windows-and-tabs.md#handed-launches)), once no
modal dialog or native chooser shows in any window
([`ModalShells.whenClear`](../qlogg-ui-swt/docs/dialogs.md#modal-shells)), so
the raise does not cover a modal and leave it out of reach. The receiver
answers `ERR` once quit has begun. After the session is written and before the
documents and workers close, quit releases `SessionLock` and then closes the
server, so a new primary reads the final file and takes the session lock at
once. `Gui` also closes the server on exit, including an exit before the first
window (SWT failed to load), so held launches get `ERR` and go to a successor or
their own windows (`awaitSuccessor`).

Only the `FileLog` setup runs between `claim` and `InstanceServer.start`, and
connections made in that gap wait in the socket backlog.

### Shutdown hook

`Gui` registers a JVM shutdown hook (`ShutdownHook`, thread `qlogg-shutdown`
from `Workers.shutdownHook`) and removes it when the event loop ends. On
SIGTERM, logoff or a parent ending the process, the hook posts `WindowSet.quit`
through the dispatcher and waits up to 3 s for the quit's finish listener; on
timeout it logs the surviving `qlogg-` threads at WARN. It touches no widget.
It then closes the `InstanceServer`, which deletes the endpoint file.

### UI-thread failures

`Gui` sets `UiFailures` as the Display's runtime-exception and error handlers
(`Display.setRuntimeExceptionHandler`, `setErrorHandler`), which SWT calls for
a failure of a listener, `asyncExec` or timer task; the event loop passes it
any failure out of `readAndDispatch` as well. Each failure is logged at ERROR
with its stack, so the recent-log warning marker shows.

| Failure | Action |
|---|---|
| Runtime exception or `SWTError` | The loop continues |
| Runtime exception or `SWTError` with a stack frame in `org.eclipse.swt.browser.`, in the failure or a cause | `GuideFailures` calls `MainWindow.failGuide` on every open main window: an open guide window closes and the guide opens through its fallback, once ([User guide window](../qlogg-ui-swt/docs/dialogs.md#user-guide-window)). The loop continues |
| More than 10 runtime exceptions or `SWTError`s within 1 s | Quit |
| Any other `Error` (`VirtualMachineError`, `LinkageError` and the rest) | Quit |

The browser row exists because WebView2 throws its initialization failure
(`Aborting Edge initialization after 5 retries`) from a callback in the event
loop, outside every `GuideWindow` call. `GuideFailures` holds the
`MainWindowSlot`s, so it reaches a window a win32 theme switch rebuilt.

The quit, on the UI thread and in order:

1. `CrashLog` writes the failure's stack to
   `<settings>/logs/crash-<yyyyMMdd'T'HHmmssSSS'Z'>-<pid>.log`, owner-only,
   with or without `-l`, and deletes the crash files past the newest 10. A
   failed write logs a WARN and the quit goes on. `FileLog.prune` leaves crash
   files alone.
2. `ErrorExitMarker` writes `qlogg_error.flag` in the settings directory,
   holding the crash file's name.
3. `WindowSet.quit` runs once and `Gui.run` returns 4. That quit saves the
   session and shows no dialog. A failure during the quit is logged and starts
   no second one.
4. Once the windows have closed, `Gui` shows the `ExitNotice`, by default
   `ErrorExitBox`: a native message box with the error on one line and the
   crash file (`ERROR_EXIT_BOX`), over a hidden shell from
   `MainWindow.iconShell`. A failure to show it logs a WARN.

When the quit throws, `UiFailures` logs it at ERROR and the loop ends at once
with status 4, the crash file and the marker written, the session not saved and
no message box; disposing the Display disposes the windows left open. The crash
file and the marker are written on the UI thread without SWT, because a dialog
or a worker may not run after an `Error`.

`Gui.run` reads the marker before the Display opens:

| Launch | Session tabs | Notice, when the marker is pending | Marker afterwards |
|---|---|---|---|
| Restores the session, without `-m` | Skipped | `NOTICE_ERROR_EXIT_FILE`, or `NOTICE_ERROR_EXIT` without a crash file | Deleted |
| Restores the session, with `-m` | Skipped | `NOTICE_ERROR_EXIT_FILE`, or `NOTICE_ERROR_EXIT` without a crash file | `noticeShown` |
| Does not restore (files given, or `-n`) | Not loaded | `NOTICE_ERROR_EXIT_LOG_FILE`, or `NOTICE_ERROR_EXIT_LOG` without a crash file; neither claims skipped tabs | `noticeShown` |

A marker holding `noticeShown` shows no notice. The `_FILE` notices name the
crash file; a marker naming anything but a `CrashLog` name counts as none. A launch that skips the tabs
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
later does not start it. It posts a probe through the dispatcher every 250 ms.

- A probe waiting over 100 ms logs a WARN with the UI thread's stack, then an
  INFO with the whole delay.
- A stall whose probe was posted before the "Main window open" line logs at
  INFO ("before the main window opened"), even when its 100 ms end after the
  line: the first paint passes 100 ms on slow machines. `Gui` calls
  `EventLoopWatchdog.windowOpened` from the task that logs that line, which
  runs after the loop's first dispatch.
- A stall inside a native dialog's own code logs at INFO ("in a native
  dialog"): Windows takes over 100 ms to open its folder dialog. The innermost
  QLogg frame of the stack is then `NativeDialogs`; a QLogg task that blocks
  while a dialog is open still logs at WARN.
- It never interrupts the UI thread.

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
`logs` folder is created owner-only, and on POSIX the file `rw-------`. The
file opens through `RegularOpen.openAppend`: a symbolic link at its name fails
the open, and so does any other file that is not regular, such as a FIFO,
without blocking.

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
| A write would take the file past 10 MiB | Moves the file to `<name>.1` and starts a new one |
| The move fails | Reopens the file and keeps appending; the move is tried again once the file has grown another 10 MiB, or at the next start. The first failure after a successful move logs a WARN |
| A write fails, or the open at a roll | Detaches the file and logs an ERROR |
| The open at the start fails | Logs a WARN; the launch continues without the file |

### Pruning

A primary instance started with the file attached runs `FileLog.prune` on a
`qlogg-lifecycle-` worker. It deletes each regular file in `logs` named
`qlogg-<pid>.log` (the name `FileLog.fileName` gives a process without the
lock), or its rolled `qlogg-<pid>.log.1`, that was modified more than 7 days
ago and whose process is not running. `FileLog.running` counts a process as
running when `ProcessHandle.of` finds it and its reported command, if any, is
`java`, `javaw` or `qlogg`: Windows ignores the low two bits of a process id,
so `ProcessHandle.of(1111)` finds a running process 1108. Both checks protect
a live instance's file: its process runs, and its writes keep it young.
`qlogg.log` and other names are never deleted.

## Architecture rules

`ArchitectureTest` holds QLogg's ArchUnit rules for every class except the
bootstrap; each rule, its reason and its fixture test are in
[Architecture rules](docs/architecture-rules.md).

## Testing

What each test class covers is in [TESTING.md](TESTING.md).
