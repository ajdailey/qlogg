# qlogg-launcher testing

Tests of [qlogg-launcher](README.md).

Classes tagged `swt` open windows and run under a display (Xvfb under
`xvfb-run`). Surefire plants `java.util.logging.config.file`
(`planted-logging.properties`) so `LogConfiguratorTest` can check that
`install` removes it. Each test builds `Gui` over `RecordingPrograms`, so no
test starts a desktop program.

Every class in the JVM shares `LogConfigurator.RECENT`, which keeps 500 lines.
A test that looks for its own log line takes `RECENT.appended()` first and
reads `RECENT.linesSince(mark)`, so the result does not depend on class order.

| Class | Covers |
|---|---|
| `GuiTest` (`swt`) | The composed application: a run with a file at a `--window-*` size and location that leaves no `qlogg-` thread; a failing UI task, too many of them, an `Error` and a quit that throws, with the exit status, saved session, marker, crash file and exit notice of each; what the next launches do with the marker, with and without the session; the skipped session's copy restoring its tabs once copied back; which bounds the first window takes and which runs save none; a launch while another holds `SessionLock` restoring and saving nothing; the quit releasing `SessionLock` before its listeners run, so a launch that becomes the primary takes it at once |
| `UiFailuresTest` | Which failures keep running and which quit, the limit of 10 failures within 1 s, a browser failure reaching the `BrowserFailures`, the crash file and marker, and a quit that throws or cannot write the crash file |
| `SessionCopyTest` | A second error keeping the first one's copy, no copy of a session without tabs, a failed copy reported, the newest 10 and the one just made kept and crash files left alone |
| `CrashLogTest` | The crash file's name, and a write keeping the newest 10 crash files and leaving other files; a linked `logs` folder loses no file |
| `LargeFileGuiTest` (`swt`) | A 3 GiB file in the temporary directory: the first line shows while indexing runs, and go to line and a thumb drag show the right line past 2^31 bytes. Needs 4 GiB free and is skipped otherwise |
| `ScreenshotsTest` (`swt`) | Runs only with `-Dqlogg.screenshots=<dir>` (`tools/screenshots.sh`): writes `qlogg-light.png` and `qlogg-dark.png` of a generated mock log. `-Dqlogg.screenshots.width` and `.height` override the 1100 x 700 window; `-Dqlogg.screenshots.tabs=2` opens a second log |
| `PortableRunTest` (`swt`) | `Gui` twice over a portable bundle, with the marker in the bundle and in its `bin/`: the second run restores the first's session, every new or changed file lies in the marker's folder and the home directory stays empty |
| `PortableGuideTest` (`swt`, Linux, not GTK 4) | `PortableGuideMain` as a child process in portable mode with no application for HTML: Help > User Guide leaves no browser data or shader cache in the home folder. GTK 4's renderer writes the Mesa cache in every run |
| `LoadedToolkitTest` (`swt`, Linux) | `LoadedToolkitMain` as a child process with `SWT_GTK4=1` and a `libgtk-4.so.1` that cannot load: SWT falls back to GTK 3, `PlatformTraits.PLATFORM` is the GTK 3 traits, and one WARN names the fallback; with neither GTK loadable, `Main` exits 3 and prints `qlogg: SWT failed to start` |
| `WindowsGuiTest` (`swt`) | `Gui` as a primary: New Window opens a second window, a handoff from a worker opens its file in the window activated last, quit closes both windows, the workers and the endpoint file; a handoff sent before `Gui` runs opens as a tab |
| `RestoredPositionGuiTest` (`swt`) | A tab restored in the background with a remembered position shows that top line, caret line and column once it is activated and sized |
| `StoreFaultsTest` (`swt`) | `Gui` over a malformed, an oversized and an unknown-version session file: each opens an empty window, exits 0 and logs a WARN. A remembered encoding the runtime does not support opens the file with detection |
| `SigtermTest` (`swt`, Linux) | `Main` as a child process restoring a two-file session, SIGTERM after both files are indexed: the process ends within the hook's bound, the endpoint file is gone, the session and positions files are written, and the hook's INFO line is in the log |
| `DesktopStartNoticeTest` | A terminal or CI launch shows nothing; otherwise the box gets the text on a Display that is disposed afterwards |
| `ShutdownHookTest` | The hook's task run directly: after a quit that finishes, an ordered quit, and a quit that never finishes, whose surviving threads it names |
| `LauncherProcessTest` | Launches as real processes through `LaunchMain`: 16 launches against a closing primary and against a killed one leave one `PRIMARY` and 15 `HANDED`, and the primary receives 15 (regression: each failed launch opened its own window); a wrong count reports each other launch's handoff log. A primary asked to open, import from or export over `instance.lock` keeps the lock, also in a group-writable settings directory accepted as a portable launch accepts it (POSIX) |
| `UnopenedNamesTest` | What a request keeps after a wildcard expansion or an unpassed name, and the message for each case |
| `HandoffDocumentsTest` | `--help`, `--version` and a usage error load no SWT class (regression: building a `Launcher` loaded SWT's GTK library before `PlatformSetup`) |
| `LauncherTest` | Help, version, exit 1 for a bad option or settings path; a settings folder others can write turning the handoff off with no lock taken; `user.home` per settings mode on Linux, the WebView2 data folder on Windows, one that cannot be prepared and one that was cleared; a launch claiming the lock of a primary that quits during its handoff; a user name that does not resolve running `ALONE` without the wait; open-document files kept by a launch whose handoff failed |
| `SuccessorWaitTest` | `Launcher.awaitSuccessor`: a claim that throws tried again, each wait bound, two polls that read the same before `ALONE`, and an endpoint replaced between the two reads of one poll. It waits on log records and that step, never on the clock |
| `LogConfiguratorTest` | The planted handlers, levels and properties are gone after `install` |
| `RetainingLogManagerTest` | `reset()` keeps the handlers once retained |
| `SettingsFolderCheckTest` | Each kind of settings folder, trusted, missing or refused: a per-user one others can write ending the launch with its reason and notice; a portable or `--settings` one starting with one WARN, its subfolders accepted and a folder outside the tree refused; a `--settings` path that is a file ending the launch; a refused parent folder starting with one WARN; a user lookup failure logging one WARN |
| `LogFileHandlerTest` | A link at the log name, to an existing or a missing file, failing the open and leaving its target (regression: the debug log appended through a planted link) |
| `FileRelayHandlerTest` | Held records written first and once, in order; records past the bound dropped and counted in one WARN; a release discarding them |
| `RefusedHandoffLogTest` (`swt`, Linux) | `Main` with `-l` as a child process whose handoff the endpoint check refuses (`rw-r--r--`) while this JVM holds the lock: the WARN, logged before the file opens, is in the child's log file once |
| `FileLogTest` | The file's location, levels and per-process name, the roll and a failed roll or reopen, a FIFO at the file's name refused (regression: the open blocked until a reader came), which files prune deletes, and a hold's records written once; a linked `logs` folder loses no file |
| `ArchitectureTest` | The [architecture rules](docs/architecture-rules.md) and their fixture tests |
| `BusyCoverageTest` | Every `Workers` submission site and anonymous `BusyWork` in `qlogg-app` has a row marked `BUSY`, `QUICK` or `UPKEEP`: a new or removed site fails, and so does a `BUSY` row that shows no busy work. Indexing and the search start their tasks in `qlogg-core` and are not listed |
