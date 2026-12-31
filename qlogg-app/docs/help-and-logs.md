# Help, logs and scratchpad

The Help menu's controller and content, the recent log lines, the event loop
watchdog and the scratchpad transforms in [qlogg-app](../README.md):
`HelpController`, `app.about`, `app.log` and `app.scratch`.

## Help commands

Each window's `HelpController` runs the Help commands except Keyboard
Shortcuts and Command-Line Options, which `ApplicationController.execute` runs.
A result that arrives after the window began closing is dropped. Every launch of
a file, folder or address goes through `LaunchCursor`: when an application takes
it, the busy cursor shows for `LaunchCursor.MILLIS` (1,000 ms) on a
`UiDispatcher` timer, since nothing reports when that application's window
appears. Open in Editor launches through `LaunchCursor.launchAsText`, falling
back to `HelpController.launch` as Open Containing Folder does, and the About
link through `openProjectPage`.

| Item | Behavior |
|---|---|
| Show Log | Shows `RecentLog`'s lines through `MainView.showLog` and clears the warning marker in every window. A WARN or ERROR line after that shows it again (`MainView.showWarningMarker`) |
| Debug Log File | Attaches or detaches `LogFiles` on a `qlogg-lifecycle-` worker and saves `log.file`. Its check mark reads `debugLogFile()`, so it stays clear when the file did not open |
| Open Log Folder, Open Settings Folder | Create the folder owner-only on a worker, then launch it |
| Report an Issue | Collects the About details on a worker, puts them on the clipboard and opens `AboutInfo.ISSUES_URL` through `MainView.launchUrl` |
| Check for Updates | Opens `AboutInfo.RELEASES_URL` through `MainView.launchUrl`; a failure logs one WARN and shows `NOTICE_LAUNCH_FAILED`. QLogg makes no connection itself |
| User Guide | Writes the guide's copy, then shows it ([User guide](#user-guide)) |
| About | About facts and the license notices are read on a `qlogg-lifecycle-` worker, then shown |
| Keyboard Shortcuts | `ApplicationController` calls `MainView.showKeyboardShortcuts` |
| Command-Line Options | `ApplicationController` shows `CommandLineParser.usage()` through `MainView.showText` |

## About

`AboutInfo` is the About dialog's content: version, Java, OS, toolkit line,
settings directory and mode, and `details()` for Copy Details. `licenseText()`
reads `LICENSE`, `NOTICE` and `THIRD-PARTY.txt`, which the build copies into
this module's jar.

## User guide

`UserGuide` is Help > User Guide's page.

### Build

At `generate-resources` the build copies commonmark-java (`commonmark.version`
in the root POM) and its GFM tables extension (BSD-2-Clause, build only) and
runs `src/build/GuideRenderer.java` with the Java source launcher.
`docs/user-guide.md` becomes one HTML page under
`target/generated-resources/guide`, with each image a `data:` URI and each
heading an `<a id>` with its GitHub anchor. The first element after the charset
meta is a `Content-Security-Policy` meta carrying `UserGuide.POLICY`
(`default-src 'none'; style-src 'unsafe-inline'; img-src data:`), so a browser
loads nothing but the inline style and the embedded images, raw HTML in the
guide included. `GuideRenderer` repeats the string because a source-launcher
script cannot load the app's classes.

- A link that leaves the page or names no heading fails the build.
- An image that is not a PNG beside the guide fails the build.
- `UserGuidePageTest` checks the shipped page's links against its anchors, the
  policy meta against `UserGuide.POLICY`, and every image source as `data:`.

### Showing the guide

`writeCopy` streams the page to `<settings>/cache/guide.html` (owner-only
folder, `AtomicFiles.writeReplacingLink`, so a symbolic link at the name is
replaced) on a `qlogg-lifecycle-` worker. The controller then
calls `MainView.showGuide`, else `showGuideElsewhere`: `launch` on the copy,
else a notice naming it. The launcher's `Gui` passes `UserGuide.embedded` to
`WindowSet.setEmbeddedGuide`, and while it is false the controller skips
`showGuide`. The view also calls `showGuideElsewhere` when its guide window
fails after `showGuide` returned true.

`embedded` is false on Linux in portable and `--settings` mode, because
WebKitGTK writes `~/.cache/QLogg` and `~/.local/share/QLogg` once the embedded
browser opens, outside the settings directory (measured with `strace -f`, an
empty `HOME`, WebKitGTK 4.1). Do not move them through `XDG_CACHE_HOME` and
`XDG_DATA_HOME`: set before the Display, that hides `~/.local/share/fonts` and
passes to launched programs; set later, it moves nothing because GLib caches
both. The shader caches move: `bin/qlogg` sets `MESA_SHADER_CACHE_DIR` and
`__GL_SHADER_DISK_CACHE_PATH`, which only the graphics drivers read, to
`<settings>/cache/shaders`, and programs QLogg launches inherit them.

## Recent log lines

`RecentLog` holds the last 500 log lines, each cut at 2,000 chars, for Show
Log. Append and snapshot each hold the deque's lock only to copy references.
The launcher's `RecentHandler` feeds it and marks WARN and ERROR lines;
`warnings()` counts them, and the warning listener runs on the logging thread
after each one.
`appended()` counts every line appended, dropped lines included;
`linesSince(mark)` returns the held lines appended after that count.

`LogFiles` is the debug log file as the controllers see it; the launcher's
`FileLog` implements it.

## Event loop watchdog

`EventLoopWatchdog` posts a probe through the `UiDispatcher` every
`intervalMillis` from a `qlogg-watchdog-` thread.

- A probe still waiting after `boundMillis` reports a stall with the UI
  thread's stack (`StallListener.stalled`; `LOGGING` logs it at WARN, or at
  INFO when its probe was posted before `windowOpened` or a native dialog
  holds the UI thread, `inNativeDialog`), then the whole delay once it runs
  (`recovered`, INFO).
- It never interrupts the UI thread.
- It ends at `stop` or when the workers close.
- `enabled()` is true when its logger takes DEBUG: at `-d 2` and above, or
  with the debug log file attached (`-l`, `log.file`).

## Scratchpad transforms

`Transforms.apply(kind, text)` runs one built-in transform: Base64 and hex to
and from UTF-8, URL decode (`+` as a space), JSON and XML format, JSON string
unescape and XML entity unescape. Nothing runs code from the text.

- Format and unescape run in `core.format`
  ([qlogg-core](../../qlogg-core/README.md#formats)); no entity, DTD or external
  reference is read.
- Input that does not fit throws `IllegalArgumentException` with the reason; a
  `core.format` refusal names the reason, line and column
  (`TRANSFORM_FORMAT_ERROR`). An input or output over `MAX_CHARS` (1 Mi) throws
  its subclass `TooLongException`.

`values(text, zone)` lists the selection's CRC32, its value in the other number
base and, for 10 or 13 digits, the epoch time in UTC and in the zone.
