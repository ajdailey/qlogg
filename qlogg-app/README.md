# qlogg-app

The command line, key bindings, controllers, view contracts and settings. It
depends on `qlogg-core` and slf4j-api, never on SWT, so every class is tested
without a display. `qlogg-ui-swt` implements the view contracts and
`qlogg-launcher` composes the two.

---

## Map

| Package | Contents | Detail |
|---|---|---|
| `app.cli` | `CommandLineParser`, `CommandLine`, `StartupRequest`, `Version` | [Views and commands](docs/views-and-commands.md) |
| `app.view` | `UiDispatcher`, `MainView` and the services it extends, listener and state types, text formatters, `UiUpdateQueue`, `NoticeQueue`, `WindowGeometry` | [Views and commands](docs/views-and-commands.md) |
| `app.command` | `CommandId`, `CommandGroup`, `Binding`, `Keymap`, `KeySequencer`, `KeyStroke`, `MenuTable`, `ShortcutOverrides` | [Views and commands](docs/views-and-commands.md) |
| `app.i18n` | `UiText`, `messages.properties`, `WindowTitles` and `Mnemonics` | [Views and commands](docs/views-and-commands.md) |
| `app.controller` | Windows, tabs, open, reload, close and quit | [Windows and tabs](docs/windows-and-tabs.md) |
| `app.controller` | `CommandPalette` | [Command palette](docs/views-and-commands.md#command-palette) |
| `app.controller` | The main and filtered views of one document: rows, copy, save, marks, follow, folds | [Document views](docs/document-views.md) |
| `app.controller` | Column view: formats, records, cells and layout | [Column view](docs/column-view.md) |
| `app.controller` | Filter tabs: derivation, growth, chains and sessions | [Filter tabs](docs/filter-tabs.md) |
| `app.controller`, `app.search` | Search, quick find, search across files, search in a folder, history and filters | [Search](docs/search.md) |
| `app.controller`, `app.highlight`, `app.theme` | Highlighters, color labels, syntax colors, keyword triggers, palette | [Highlighting](docs/highlighting.md) |
| `app.controller` | Timestamp formats, Go to Time, time sync, time spread | [Timestamps](docs/timestamps.md) |
| `app.config` | Settings directory, `qlogg.conf`, color scheme files, positions and session stores, session lock | [Settings](docs/settings.md) |
| `app.ipc` | Single-instance lock, endpoint and handoff protocol | [Single instance](docs/single-instance.md) |
| `app.about`, `app.log`, `app.scratch`, `app.controller` | About, the user guide, recent log lines, the watchdog, Help commands, scratchpad transforms | [Help, logs and scratchpad](docs/help-and-logs.md) |

## Controller threading

Every controller is confined to the UI thread and never blocks it.
`ArchitectureTest` (`qlogg-launcher`) rejects `Future.get`, `Thread.join`,
`Thread.sleep`, `OperationHandle.await` and `CountDownLatch.await` in
`app.controller` and `app.command`.
Controllers call no `System.getProperty` or `getenv` (`ArchitectureTest`); the
platform comes from the view (`MainView.system()`), except the default keymap,
which `Keymap.defaults()` takes from `OsTraits.current()`. Public controller
methods return `LineSet`, never `MutableLineSet`.

A blocking call in `app.controller` (file I/O, `LogDocument` open and close,
settings load and save, line reads; the list is `BLOCKING` in
`ArchitectureTest`) is allowed only:

- in a method annotated `@WorkerThread`;
- in `run` of an anonymous `Runnable` that its creating method passes to
  `Workers`, directly or through a helper of the same class that takes a
  `Runnable`.

A creating method that also creates another anonymous `Runnable` or takes a
method reference does not qualify, because the bytecode does not show which
task it submits; annotate that `run` instead. A `@WorkerThread` method is
called only from such code, so annotating a UI-thread method fails at its
caller. Method references to blocking methods are not checked.

Controllers run work on these `Workers` pools:

| Thread prefix | Work |
|---|---|
| `qlogg-index-` | Open, paste, reload, reopen, session restore, indexing, record scans |
| `qlogg-read-` | Row and line reads: copy, save, selected text, column fits, Show Record, Open Path at Caret, caret times, fold classification, the marks list |
| `qlogg-search-` | Search, folder search, quick find, mark toggles, range selection, overview bins, time search, trigger scans, filtered-view snapshots |
| `qlogg-cpu-N` | CPU steps (`CpuSteps`) of quick find, trigger scans, linear time search, range matching, mark toggles, context rows, the marks snapshot, copy and save text; the submitting worker parks while a step runs. The UI thread itself submits mark steps in a filter tab with over 75,000 marks and scratchpad transforms of over 65,536 chars |
| `qlogg-lifecycle-` | Settings writes, document close, quit, imports and exports, path checks, About facts, Help actions |

Every worker that reads a document runs inside `LogDocument.enter` and `exit`.
After close begins, `enter` fails and the worker posts its empty result.

## Testing

Tests run without a display, over `FakeView` and `ManualUiDispatcher` with real
workers, files and file monitor, and log through `slf4j-jdk14`. The harness and
coverage by class are in [TESTING.md](TESTING.md).
