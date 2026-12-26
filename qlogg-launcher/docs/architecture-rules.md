# Architecture rules

The ArchUnit rules of [qlogg-launcher](../README.md).

`ArchitectureTest` checks every class except the bootstrap, which
`BootstrapArchitectureTest` keeps on the JDK; test classes and test jars are
not imported. A rule is never deleted to pass a build. A needed violation is
an `ignoreDependency` or a narrowed predicate naming the class, approved and
recorded with the design's rule table.

A rule with a fixture test is shown to fail: a fixture class in an
`archfixture` package of the test sources breaks it, and the test asserts that
the rule's report names the violation, and not the allowed call beside it where
the fixture has one. Fixtures are test classes, so the rules over the main
classes never see them.

| Rule | Why |
|---|---|
| SWT only in `ui.swt` and `launcher` | Model and controllers test without a display |
| No dependency on `org.eclipse.swt.internal` | Public SWT API only, so GTK3 and GTK4 behave the same |
| No `Class.forName`, `getDeclared*`, `getMethod`, `getField` or `setAccessible` in any class except `Win32Stacking`, `CocoaStacking`, `GtkX11Stacking`, `Gtk4ToolItemSizing`, `Win32ListBox`, `Win32FieldTheme`, `Gtk3NativeNames`, `GtkX11Raise`, `Win32ElevatedDrop`, `Win32MenuThemes`, `WindowsForegroundRights`, `Flock` and `PosixRegularOpen` (`reflectionOnlyInExceptionClasses`) | Reflection into SWT and the Java 21 foreign-function API, a preview reached by reflection, stays in listed Public SWT API exceptions |
| `SWT.getPlatform()` and the string `SWT_GTK4` only in `ui.swt.platform`; no `System.getenv` elsewhere in `ui.swt` or in `launcher` (`platformOnlyInTraits`) | View-layer platform code stays in `ui.swt.platform`, behind a seam `PlatformTraits` chooses |
| A string starting `org.eclipse.swt.internal.` (system properties, class names) only in `ui.swt.platform` and the reflection classes above (`swtInternalNamesOnlyInPlatformClasses`) | SWT internal properties and class names go through `PlatformTraits`; the check reads each class file's constant pool |
| Outside `ui.swt.platform` and `core.util.os`, no call of a boolean `PlatformTraits` or `OsTraits` method other than the value traits (`behaviorOnlyThroughSeams`) | Platform behavior goes through a seam interface the traits choose; a trait answers a value |
| No call of `Display.getSystemMenu`, `getSystemTray`, `getSystemTaskBar`, `isSystemDarkTheme` or `Program.findProgram` outside `ui.swt.platform` (`platformQueriesOnlyInThePlatformPackage`) | Their answer is the platform; shared code takes it from a seam or a value trait |
| `Program` only in `SwtSystemPrograms` and `NativePrograms` (`programOnlyInSystemPrograms`) | Every desktop launch goes through the `SystemPrograms` a window is built with, so a test's stub starts no program |
| A value trait (`macKeys`, `macKeymap`, `takesCtrlShiftZero`, `runsInsteadOfOpening`, `keepFileClosedByDefault`, `watchServiceByDefault`, `fileNamesIgnoreCase`) is called only by the classes `VALUE_TRAIT_CALLERS` names (`valueTraitsOnlyInReviewedCallers`) | ArchUnit does not see a condition, so each new caller is reviewed: it passes the value on, or calls a seam instead |
| The string `os.name` only in `core.util.os` (`osNameOnlyInTheOsSeam`); no `OsTraits.current()` in `app.controller` | Operating system checks go through `OsTraits`, and tests choose the system; the check reads each class file's constant pool, since ArchUnit does not see call arguments |
| `ui.swt.TextGrid` does not depend on SWT | Column geometry and hit testing test without a display |
| A code unit that creates a `Shell` with an owning `Shell` calls `DialogColors.apply` (`ownedShellsTakeDialogColors`) | A dialog built without `Dialogs.shell` still takes the dark win32 dialog colors |
| A code unit that creates a `Shell` other than `MainWindow`'s top-level shells (the main window's, and `iconShell`'s for the exit message box and `BrowserRetirement`) calls `Dialogs.inheritIcons` (`ownedShellsInheritIcons`) | Every dialog and tool window carries the main window's icons |
| No `setImage` on an `Item` or a `Button` outside `ToolIcons`, except `TabStrip`, `TabList` (tab dots) and `NativeCellImages` (`iconsOnlyThroughToolIcons`) | An icon takes the ink for the background it shows on |
| A native `TabFolder` is created only in `ui.swt.platform` (`tabFoldersOnlyThroughDialogTabs`) | A dialog takes its folder from `PlatformTraits.dialogTabs`, dark after a dark win32 start |
| A `List` is created only in `Dialogs.list` (`listsOnlyThroughDialogs`) | Every list takes its style and any per-platform handling there |
| `Table.setLinesVisible` is called only in `ui.swt.platform` (`gridLinesOnlyThroughDialogColors`) | A table shows its lines through `Dialogs.gridLines`, drawn dark in a dark win32 dialog |
| A string starting `org.eclipse.swt.internal.win32.Table` only in `Win32HeaderLines` (`headerLineKeyOnlyInWin32HeaderLines`) | The header divider color key is a Public SWT API exception confined to one class |
| `Dialog.open` (file, folder and color choosers and message boxes) is called only in `ui.swt.NativeDialogs` (`nativeChoosersOnlyThroughNativeDialogs`) | A window rebuild for a theme switch waits only for a chooser `NativeDialogs` counts |
| `core` does not depend on `app`, `ui` or `launcher`; `app` not on `ui` or `launcher` | Layering |
| `core.{io, text, index, search, watch, concurrent}` not on `core.model`; `app.view` not on `app.{controller, config, cli, ipc}`; `ui.swt` not on `core.{io, index, concurrent}` | Layering |
| No package cycles | Layering |
| `core.util` depends on no QLogg class outside `core.util` (`utilitiesDependOnNoOtherPackage`) | Utilities stay leaf classes |
| `ui.swt` uses `core.{search, watch}` only for their enums | Views read controller state, not the search and file-watch model |
| Views do not depend on `LogDocument`, `MutableLineSet`, `LineReader` or `FoldMap`, and do not call `Viewport` mutators | The controller owns the document, the sets and the viewport |
| Views do not call `Highlighter.of` or `compile` | `HighlightComposer` and `HighlightSetsEditor` compose and validate rules |
| `ui.swt` does not call `ApplicationController.isFavorite`, `debugLogFile`, `runSearchOnAdd` or `ThemeController.mode` | `CommandStates` computes check item state |
| `app.controller` classes other than `WindowSet` and `ApplicationController` do not call `ApplicationController.windowSet()` (`helpersDoNotReachTheWindowSet`) | Each helper takes a narrow host interface |
| Main code does not call the `DocumentServices` constructor without the held lock (`mainCodeCarriesTheHeldLock`) | Every path check rejects the instance lock file |
| `app.controller.TextExporter` does not depend on `app.view` | The exporter runs on a worker; its caller posts the result to the UI thread |
| Public `app.controller` methods do not return `MutableLineSet` | Views cannot change marks or results |
| `app.controller` reads no system property or environment variable | Tests choose the platform through the view |
| Every `UiText` constant is read outside `UiText` | No unused bundle entry |
| `java.util.logging` and `org.slf4j.jul` only in `launcher` | Everything else logs through slf4j; only the launcher sets handlers, levels or the `LogManager` |
| No `Charset.forName` or `Charset.availableCharsets` outside `Charsets` (`charsetLookupsOnlyInCharsets`) | Every charset name, alias included, resolves `windows-1252` to `Windows1252` |
| Field, parameter and return types, generic arguments included, name a collection interface, never a class that implements `Collection` or `Map`; exception `Properties` (`collectionsDeclaredByInterface`) | The class appears only after `new`; locals are a review item |
| No `java.net.http`, `URLConnection`, `Socket`, `ServerSocket`, `DatagramSocket`, `DatagramChannel`, `AsynchronousSocketChannel`, `URL.openStream` or `getContent`, or `InetAddress.getByName` or `getAllByName`; `SocketChannel` and `ServerSocketChannel` only in `app.ipc` | No network calls from QLogg's own code |
| No `ProcessBuilder`, any `Runtime.exec` overload, object streams, `XMLDecoder`, or `java.util.Random` and its subtypes other than `SecureRandom` | Security |
| `System.exit`, `Runtime.exit` and `Runtime.halt` only in `launcher.Main` | `main` exits only for a nonzero status, after `Gui.run` has disposed the Display |
| No `Display.syncExec` or `syncCall`; `Display.asyncExec`, `timerExec` and `execute` only in `SwtUiDispatcher` | A worker never waits on the UI thread; submissions after disposal are dropped |
| No `Future.get`, `Thread.join`, `Thread.sleep`, `Object.wait`, `Lock.lock`, `Condition.await`, `Semaphore.acquire`, `BlockingQueue.put` or `take`, `CountDownLatch.await`, `OperationHandle.await`, `Charset.availableCharsets` or `java.nio.channels` in `ui.swt` and `app.view` | The UI thread never blocks |
| No `Future.get`, `Thread.join`, `Thread.sleep`, `OperationHandle.await` or `CountDownLatch.await` in `app.controller` and `app.command` | Controllers run on the UI thread |
| In `app.controller`, blocking file, document and settings calls only in `@WorkerThread` methods or tasks submitted to `Workers`; `@WorkerThread` methods called only from those | Controllers run on the UI thread |
| No `new Thread`, `Thread.ofVirtual`, `ofPlatform`, `startVirtualThread`, `Executors`, pool constructors, `ForkJoinTask`, `CompletableFuture` `*Async` calls, `BaseStream.parallel` or `Arrays.parallel*` outside `Workers`; the last four run on the common `ForkJoinPool` | One owner for every thread |
| `LogDocument.open` and `ofText` only in `app.controller.DocumentOpener` within `app` | A document whose open ends after its window closed is closed, not leaked |
