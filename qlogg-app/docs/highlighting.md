# Highlighting

Highlighter sets, color labels, automatic set selection, keyword triggers and
the palette in [qlogg-app](../README.md): `app.highlight`, `app.theme`, and
`ViewFeatures` and `TriggerController` in `app.controller`. The `Highlighter`
that colors rows is in `qlogg-core`.

## Settings and commands

`ApplicationController` applies highlight settings (`setHighlightSettings`,
`toggleHighlightSet`, None): each change saves at once and recolors every tab.
`importHighlights` and `exportHighlights` run `HighlightFile` on a
`qlogg-lifecycle-` worker and report to a `SettingsFileListener`. Color label
commands read the focused view's selected text on a worker, then change the
document's labels.

| Class | Contract |
|---|---|
| `HighlightSettings` | The sets (at most 256, distinct ids), the active ids (unknown ids dropped), 9 `ColorLabel`s and the `MatchHighlight`. `rulesInApplyOrder` puts the top rule of the first active set last, so it wins; `withImported` appends only sets with new ids |
| `HighlightSetsEditor` | The Configure Highlighters model over a copy of the sets: add, remove, move and rename sets and rules, within `MAX_SETS` and `MAX_RULES`. Each edit returns the index to select next; an out-of-range index changes nothing. `setRule` keeps a rule that does not compile and returns `validate`'s message, which also covers the comment template's regex |
| `LabelState` | One document's labeled texts. `apply(n, text)` moves a text to label n, or removes it when it has n; `next` steps the cycle (labels with `cycle`), and removes a labeled text's label while still advancing. At most 256 texts, charged 56 bytes per text plus 2 per char |

`HighlightFile` reads and writes the keys listed in its Javadoc; a rule's
column is `.column`, written only when set.

- `load` (`qlogg.conf`) skips a malformed set or rule, including a column over
  256 chars, and keeps the default for a malformed label.
- `read` (an export) takes the user's path through `SafePaths.logFile` and
  rejects the whole file with `FilterFile.FormatException` when it is over
  1 MiB, lacks `version=1`, holds over 256 sets or holds a malformed set or
  rule. `write` replaces the file through `AtomicFiles.writeUserFile`.
- In both, a malformed trigger value (a flag not `true` or `false`, a template
  over 1,000 chars) turns off only that action, with one WARN per call. A rule
  without trigger keys loads with `RuleTrigger.NONE`.

## Rule composition

`HighlightComposer.compose` returns one document's rules, lowest priority
first:

1. the active sets (`rulesInApplyOrder`), or only the automatic set while a set
   has its id;
2. the match rule of the last search;
3. the color labels in the palette's colors.

`matchRule` returns null when the match highlight is off, for empty text, for a
combined or inverse search, and for a pattern over
`HighlightRule.MAX_PATTERN_CHARS` (4,096). The length includes the whole-word
wrap `(?<!\w)(?:...)(?!\w)` from `StandardMatchers.wholeWord` and the `(?i)`
prefix below.

The match rule folds case as the search did. A case-folded literal for which
`StandardMatchers.foldsAsciiOnly` holds (an ASCII literal in a byte-aligned,
ASCII-compatible encoding, Hide ANSI Colors off) ran as a byte search, so the
rule is a quoted regex behind `(?i)` and `k` does not color U+212A KELVIN SIGN.
Every other case-folded search folds with `UNICODE_CASE`. `LastSearch` carries
the encoding, the toggles and the Hide ANSI Colors state the search ran with,
so `app.highlight` does not depend on `app.view`, which would form a package
cycle. `DocumentController` reads the Hide ANSI Colors state on each search
state change, because the toggle reruns no search.

`triggerRules` returns the active or automatic set's rules, highest priority
first, for `TriggerController`.

## Automatic highlighter sets

`ViewFeatures` applies the view settings to each new document and tries the
`HighlightSelector`s in order. The first match colors that document with the
chosen set instead of the active sets
(`DocumentController.setAutoHighlightSet`). A Highlighters menu choice while
that document shows drops its automatic set.

| Selector | Evaluated |
|---|---|
| File-name glob | On the UI thread, through the core `GlobMatcher`: the platform's glob syntax and case rule, in time linear in the name, so no pattern backtracks |
| First-line regex | On a `qlogg-read-` worker over the first 4 KiB, decoded, through the core `BoundedChars` (at most `8 * length + 65,536` chars, the highlighter's bound); past the bound it counts as no match |

## Keyword triggers

`TriggerController` (`DocumentController.triggers()`) applies the `Triggers` of
the rules `HighlightComposer.triggerRules` returns. `refreshHighlights`
rebuilds them when the rules change; a running scan keeps the rules it started
with.

### Scope

Triggers act on complete lines appended after the first indexing pass ends.

- A reload or reopen creates a new controller, so a first pass, `F5` and an
  automatic reopen never fire.
- A partial last line is scanned once it ends.
- Growth that arrives while no rule acts is skipped, so a rule added later does
  not act on it.

### Scans

Each flush with unscanned growth and no scan running starts a scan on a
`qlogg-search-` worker under `LogDocument.enter`. The scan runs `Triggers.scan`
in batches of 4,096 lines to the indexed end, each batch a CPU step
(`CpuSteps`) over a fresh read of the index, and posts each batch. `detach`
cancels its token. A scan that fails to read keeps its position; the next starts
when the complete line count changes.

On the UI thread, a batch:

- logs each template failure at WARN;
- repaints after marks;
- calls `followStoppedByTrigger` for a stop-follow match;
- notifies `TriggerListener`s.

`followStoppedByTrigger` does nothing while not following. Otherwise follow
turns off, and `DocumentHost.followStoppedByTrigger` shows a notice naming the
rule (pattern cut to 60 chars) and line for the shown tab, or sets
`FOLLOW_STOPPED` for another.

### Limits

- A mark or comment refused by `RESULTS` or the 1,000-comment cap shows one
  notice per scan, naming the tab.
- Quiet lines stay in a `MutableLineSet` charged to `RESULTS` until the
  document closes. When the share refuses them, the set is cleared and a notice
  shows; quiet lines then count toward the tab dot again for that document, and
  later scans keep none.

## Syntax colors and highlighters

Syntax colors (`view.syntaxColors`, View > Syntax Colors) tokenize each row with
the core `LogTokens` and paint each `TokenKind` in the palette's
`TokenColors`. `ViewFeatures` sets the flag on each new document and, on the
command, saves it and calls `DocumentController.setSyntaxColorsBoth` on every
open document, which re-reads both views. Precedence on a row, highest first:

| Layer | Text color |
|---|---|
| Selection | `selectionText` |
| Highlighter span with a text color: a span rule, the match highlight or a color label | The span's color |
| Highlighter span without a text color | `text` |
| Whole-line rule with a text color or a background | Its text color, else `text`, over the whole line; no tokens are read for the row |
| Token | Its kind's color |
| Other text | `text` |

Token colors meet 4.5:1 only on the palette's own grounds, so a highlighter
background never shows a token color. A color label is a span rule over its
text: the rest of a labeled line keeps its tokens.

## Palette and theme

`Palette` holds the log view, gutter, overview bar, tab dot, time-spread, gray
color label and token colors as `Rgb` values (`LIGHT`, `DARK`).
`ThemeController` resolves `ui.theme` (`ThemeMode`) against
`ThemeService.systemDark()`, and `view.colors` against `ColorSchemes`, and
pushes a new palette to `PaletteListener`s:

| `view.colors` | Palette | Native controls |
|---|---|---|
| `follow` (Follow theme), or an id that names no scheme | `LIGHT` or `DARK` from `ui.theme`; `SYSTEM` follows the service's change events | Follow `ui.theme` |
| `light`, `dark` | `LIGHT`, `DARK`, through every theme and system change | Follow `ui.theme` |
| A scheme id | The scheme's, through every theme and system change | Follow `ui.theme` |

Each mode change, and each system change in `SYSTEM`, calls
`ThemeService.preferDark` with the theme's side, never the scheme's. When that
side changes, `PaletteListener.themeChanged(dark)` fires after any palette
change; `ThemeController.dark()` reports the side.

`ApplicationController.theme()` is the `ThemeController`. The View menu's theme
items call `setTheme`, which saves `ui.theme` and calls
`ThemeController.setMode`. Tools > Preferences saves `view.colors` through
`setViewOptions`, which calls `ThemeController.setColors`.

### Color schemes

`ColorSchemes.all()` lists `LIGHT` and `DARK` as Light and Dark, then the nine
schemes of `ColorSchemes.BUNDLED`, each a complete `Palette`, then the user's
schemes from `SchemeStore` ([Settings](settings.md#color-scheme-files)).
`ColorSchemesTest` holds Light, Dark and every bundled scheme to these contrast
floors:

| Color | On | Floor |
|---|---|---|
| `text` | `background`, `currentLine`, `gutter`, `match`, `mark`, `resultRow`, `contextRow`, `labelGray` | 4.5 |
| `selectionText` | `selection` | 4.5 |
| Default color label text, or `text` for the gray label | The label background | 4.5 |
| `NEW_RULE_FOREGROUND` | `NEW_RULE_BACKGROUND` | 4.5 |
| `lineNumbers` | `gutter`, `background` | 4.5 |
| `matchMarker`, `markMarker` | `gutter`, `overview`, `currentLine` | 3 |
| `overviewFrame` | `overview` | 3 |
| Tab dots, `spreadPause`, `spreadActivity` | `overview`, `gutter`, `background` | 3 |
| Each `tokens` color | `background`, `currentLine`, `contextRow`, `resultRow` | 4.5 |

`text`, `background`, `selection`, `selectionText`, `currentLine`,
`lineNumbers` and `gutter` equal QCaret's for the same scheme id; `overview`
takes `gutter` and `overviewFrame` takes `lineNumbers`. `tokens` holds QCaret's
token foregrounds for the same scheme id, except the warning (`escape`) color
of Sandstone and Nightwater, an orange kept apart from the error red. Error,
warning and info are three distinct colors in every built-in scheme. To meet a
floor, a color moves toward black or white only as far as the floor needs;
`lineNumbers` changes lightness only, to 4.75 or more on `gutter` and
`background`. The text moves against `background`, `currentLine` and `gutter`;
the other row colors move against the text.

A palette change recolors every tab's match highlight, whose default color is
the palette's, and the color labels (`ColorLabel.forPalette`): on a dark
palette a label still at its default colors paints with the dark default, and
the default gray label, which keeps the line text color, takes `labelGray`.
Colors the user set, highlighter colors included, never change. A new
highlighter rule is `NEW_RULE_FOREGROUND` on `NEW_RULE_BACKGROUND`, readable on
every palette.
