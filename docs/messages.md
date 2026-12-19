# Messages: diagnostics and consequences (design)

Status: **design approved; steps 1 to 4 implemented** (1a: texts as `MessageText` in the language maps; 1b: reading yields `Diagnostic`s; 2: the editors show severities, Run runs up to an error, D7; 3: actions read `Consequence`; 4: import dialog, previews, normalize notice, run state as facts). Decisions are marked **(D?)** and listed at the end.

Errors, warnings, silent warnings, "not supported", language-switch changes and normalization hints are produced in
several places today and shown in several forms. This design gives them one model, one source per fact and one rule
for where each appears and how it is worded. It extends [latest results and diagnostics](latest-results.md), whose
severity rule it keeps: **an error stops running where it is reached, a warning does not** **(D7)**.

## Today

| Fact | Produced by | Shown as |
| --- | --- | --- |
| Unreadable / unsupported / unknown name / redeclared | `ProgramAnalysis.warnings` (`SourceWarning`) | underline, severity *warning*; texts from language maps, reason matched by its **English text** (`UnsupportedReason.of`) |
| Unreadable drafts | `UncommittedChanges.unreadable` (client) | underline, severity *error*, a second text for the same fact |
| Reading changes (`i++` → `i = i + 1`) | `ConversionAnalysis.reading` | gutter warning sign "Sprachwechsel: …", diagram notes |
| Behavior differences, silent or not | `ConversionAnalysis.differences` | gutter warning sign; silent ones only with the setting (filtered in `UncommittedMarks`) |
| Intrinsics | `ConversionAnalysis.intrinsics` | gutter info sign |
| What switching to *L* does | `ConversionAnalysis.targets` | tab badge and the box below the tab (disabled / warned), language dialog |
| What a switch did | the switch's own `PipelineResult.notices` (a **second** computation) | red line or closed yellow chip in the footer's notices row, opening above it |
| Switch failure | `EvaConversionFailure` | notices row **and** error underline |
| What running converts | `Analysed.running` | warning icon and tooltip on Run and green flags |
| Why it cannot run | `ProgramRunState.Blocked`, re-formatting `SourceWarning`s itself | disabled Run, tooltip |
| Normalization | `ConversionAnalysis.normalization` | commit button "Normalisieren" with warning icon, tooltip |
| Unsupported parts of an import | `UnsupportedPart` | import dialog, `line: label` without reason |
| Preview cannot run | `ProgramRun.unrunnable` or the failed annotation (`PreviewRuns.outcome`) | preview |

Problems: the same fact (an unsupported statement) comes from three sources with three wordings
(`SourceWarning`, `UnsupportedPart`, `TargetConversion.Blocked`); severities are chosen by the views and contradict the
rule (unsupported code is a *warning* in the gutter but blocks Run); two translation mechanisms; four list formatters
(`EvaConversionTexts.lines`, `ProgramRunState.located`, `CodeComponentControls.commitWarning`, the import dialog).

## Model

Two kinds of messages, kept apart because they answer different questions:

1. **Diagnostic** – *what is true of this code?* Belongs to a state and a place in its text.
2. **Consequence** – *what would this action do?* Belongs to an action on a state: run, switch to a language,
   normalize, convert a pseudo answer, import.

```scala
// core: it.evadid.vm.diagnostics
enum Severity { case Error, Warning, Info }   // Error: stops a run where reached, does not convert; Warning: runs, matters; Info: neither

final case class Diagnostic(kind: DiagnosticKind, severity: Severity, silent: Boolean,
    location: Option[PipelineLocation], path: Option[StructurePath], subject: String,
    message: MessageText)

enum DiagnosticKind {                  // literal persisted names, as elsewhere
  case Unreadable, Unsupported(reason: UnsupportedReason), UnknownName, Redeclared,
    Redefined,                         // a function defined again: the later one replaces it
    RunFailed,                         // runtime error of the last run (via LatestResult)
    ReadingChange(pattern: PatternId), // runs as rewritten, e.g. i++ as i = i + 1
    BehaviorDifference(id: BehaviorDifferenceId),
    Intrinsic
}

enum Consequence {                     // generalizes TargetConversion
  case Blocked(errors: Vector[Diagnostic])
  case Unchanged
  case Changes(changes: Vector[ConversionChange])
}
```

- **Severity is decided where the fact arises** (reader, converter, run), never by a view:

  | Kind | Severity |
  | --- | --- |
  | Unreadable, Unsupported, RunFailed | Error |
  | UnknownName, Redeclared | Error **(D1)** |
  | Redefined | Warning (the program runs with the later definition) |
  | ReadingChange, BehaviorDifference | Warning (`silent` from `BehaviorDifference.silent`) |
  | Intrinsic | Info |

- **"Not supported rather than strange"** becomes a closed rule: every construct is supported with the language's
  behavior, supported with a `BehaviorDifference` (warning), or `Unsupported` (error: it does not convert, and a run
  stops when it reaches it). There is no fourth "partly supported" state: nothing unsupported runs, but everything
  before it does **(D7)**.
- **One source per fact.** Reading (`ProgrammingStateConverter`) yields the diagnostics of a state once;
  `UnsupportedPart`, `SourceWarning` and the unsupported case of `TargetConversion.Blocked` are derived from or replaced
  by it. `Consequence.Blocked` *references* the state's error diagnostics instead of re-wording them.
- **One translation mechanism** **(D2)**: a message is a language-map entry with arguments (`MessageText`, see
  [Translations](#translations)), made where it arises and put into words only by the client.

## Where each appears

| Place | Shows | Never shows |
| --- | --- | --- |
| **Text** (underline + gutter sign) | Diagnostics of the shown state: Error red, Warning yellow, Info neutral; silent warnings only while the setting enables them, else invisible **(D3)**. After a short pause while typing ([latest results](latest-results.md#ux)). | Consequences of actions not taken |
| **Action** (tab, Run, green flag, commit/normalize button) | Its `Consequence`: disabled with the errors when blocked, warning icon with the changes, nothing when unchanged. Tooltip and accessible description carry the same list. | Diagnostics unrelated to the action |
| **Dialog** | Questions before an action that rewrites the answer (language dialog, pseudo answer, import): the same `Consequence` as the action shows. | Ongoing state of the code |
| **Notices row** (toolbar) | Only the outcome of an action the student just took: a failed switch, or a switch/normalize that changed code **(D4)**. Dismissible; gone when the answer changes. | Diagnostics, questions already shown as dialog |
| **Result views** (console, preview, debugger) | `LatestResult.Outdated(reason)` with the first error. | Their own copy of a message |

Consequences per action:

- **Run** **(D7)**: runs optimistically, as far as the code goes. Blocked only when nothing can run. The written
  Python of a run puts a call that raises at each unsupported or unreadable part, so the run stops there and the
  console shows it like any runtime error ("Angehalten bei Code, der nicht ausgeführt werden kann: args"). Run shows the warning sign with the
  errors ("Hält an, wenn erreicht: Zeile 4: …") and the reading changes running relies on; these are the same
  `ReadingChange` warnings the text shows, so "Sprachwechsel: …" gutter notes become plain warnings without the prefix.
- **Switch to L**: errors → blocked; else what reading *and writing L* change. Writing changes appear only here, not
  in the gutter **(D5)**. The notices row after the switch uses the same function on the switch's result
  (`ConversionAnalysis.target`), not `PipelineResult.notices`.
- **Normalize**: the `Normalization` changes. Like every action that changes code, the button carries the warning sign
  with its change list **(D6)**.

Rule for actions: an action whose `Consequence` is `Changes` shows the warning sign and the list (tab, Run, green flag,
Normalize); `Blocked` disables it with the errors; `Unchanged` shows neither.

## Wording

One formatter (client) for every list item, replacing the four:

```
{Definition}, Zeile {n}: {code} – {message}
Main.draw(int), Zeile 4: n++ – wird zu n = n + 1.
```

- A heading says the situation, the items say what and where: "Kann nicht ausgeführt werden:",
  "Der Wechsel nach Python ändert:", "Zum Ausführen wird dein Code so umgewandelt:".
- Messages are one sentence from the student's view: what happens and, for errors, why it is not supported.
  No class names, no "intrinsic", no English fallbacks in views.
- Errors say what to do where it is clear ("Bitte die Syntax prüfen."); unsupported ones state the reason from
  `UnsupportedReason`.

## Translations

Today two mechanisms exist: core messages as `LanguageMap`s written in Scala (`PipelineMessage(english, german,
french)`, about 76 in 29 files: patterns, behavior differences, steps), and `SourceWarning`, which carries an English
reason that the client matches back to an `UnsupportedReason` (`UnsupportedReason.of(english)`) to look up
`SourceWarning-Reason…` in the language maps. Decision **(D2)**: one mechanism, the language maps. Core names a text
by its entry and arguments; only the client turns it into words.

```scala
// core: a text to show, not yet in words; persisted names are literals
final case class MessageText(id: LanguageMapContentId, args: Vector[MessageArg] = Vector.empty) derives ReadWriter
// args fill the entry's `_` places in order (docs/language-map-texts.md)

enum MessageArg derives ReadWriter {
  case Code(text: String)        // quoted as written: "class Dog extends Animal", "n++"
  case Number(value: Int)        // a line, a count
  case Text(text: MessageText)   // another entry, e.g. the reason of an unsupported statement
}
```

Entries live in the `interactionEditor` maps under one editor key, `InteractionEditorLabel.Message`, named after the
literal ids that already exist, so no second naming scheme:

| What | Entry | Example (`map-de.json`) |
| --- | --- | --- |
| Diagnostic kind | `Message-<kind>` | `Message-Unsupported`: „_“ ist gültiger Code, wird hier aber nicht unterstützt: _ |
| Unsupported reason | `Message-Reason<UnsupportedReason.id>` | `Message-ReasonInheritance`: Vererbung (eine Klasse, die von einer anderen erbt) hat keine gemeinsame Form. |
| Pattern | `Message-Pattern-<PatternId>` | `Message-Pattern-java-increment`: _ wird zu _. |
| Behavior difference | `Message-Difference-<BehaviorDifferenceId>` | `Message-Difference-java-int-division-overflow`: Division zweier unbekannter Variablen: … |
| Normalized passage | `Message-NormalizedChanged`, `…Added`, `…LeftOut`, `…Spacing` | Geändert: _ |
| Pipeline step | `Message-Step-<PipelineStepId>` | |

```scala
// core, where reading finds an unsupported statement
Diagnostic.unsupported(subject = "class Dog extends Animal", UnsupportedReason.Inheritance, location)
// message = MessageText(InteractionEditorLabel.Message("Unsupported"),
//   Vector(MessageArg.Code(subject), MessageArg.Text(UnsupportedReason.Inheritance.text)))
// UnsupportedReason.text = MessageText(InteractionEditorLabel.Message(s"Reason$id")), entries named literally

// client: the one resolver, used by every view (EvaEditorLabels.messages)
texts.map(found => (message: MessageText) => message.in(found))   // fills the `_` places in order, recursively
```

- `MessageText.in(text)` fills the template's places, in English order for every language, with the texts `text` finds; it never chooses a language. Only the
  client calls it, with the current language's texts (`EvaEditorLabels.messages`, the same language-map lookup and
  fallback as every other label), so missing translations fall back as they do today, and texts can be changed in the
  JSON maps without touching Scala.
- `PipelineMessage` and `LanguageMap` fields of `PipelineDiagnostic`, `PipelineStepInfo`, `BehaviorDifference`,
  `ConversionChange` and `TargetConversion.Blocked` become `MessageText`; the 76 texts move to the maps (English,
  German, French, Danish as the maps have them). `PipelineDiagnostic.text` (for logs and exceptions) is the
  language-free `MessageText.technical`: the entry's id with its arguments, so core reads no map.
- `SourceWarningLabels` and its English-text matching go; the `SourceWarning-*` entries become `Message-*` entries.
- A client spec checks that every `MessageText` id core can produce has an English entry, extending the existing label
  check (ids are named literally so that it finds them).

## Notices row after an action (D4)

Today a successful switch that changes something shows a yellow box: a bold heading and every message as a line,
without place or code; a failed switch a red box. Both stay until the answer changes or the student closes them.

Proposal: one line, expandable with a native `<details>` (keyboard and screen reader for free), same list format as
the tab tooltip before the switch:

```
⚠ Nach Python gewechselt – 3 Änderungen  ▸                                    ×
```
expanded:
```
⚠ Nach Python gewechselt – 3 Änderungen  ▾                                    ×
  • Main.draw(int), Zeile 4: n++ – wird zu n = n + 1.
  • Main.draw(int), Zeile 9: x += 1 – wird zu x = x + 1.
  • Main, Zeile 2: private – geht verloren: Python kennt keine Sichtbarkeit.
```
failed (always expanded, nothing to hide; the place is also underlined in the code):
```
⛔ Wechsel nach Python nicht möglich – Zeile 7: while-else wird nicht unterstützt.         ×
```
- Normalizing gets the same row ("Normalisiert – 2 Änderungen").
- Line numbers refer to the text *before* the action, which the row says by quoting the code.
- With D5, this row is the only place where writing changes are visible after the switch, so it stays until the
  student closes it or changes the answer, as today.

## Architecture

- **Core** `ProgramDiagnostics.of(state): Vector[Diagnostic]`, computed by the worker with the analysis it already
  runs (one request per state: `ProgramAnalysis` and `ConversionAnalysis` share reading). `ConversionAnalysis` keeps
  only consequences (`targets`, `normalization`, run changes).
- **Client** one `EditorDiagnostics` per editor: the latest core diagnostics, lines shifted by `LineShift`
  ([latest results](latest-results.md#model)), plus unreadable drafts as `Unreadable` errors from
  `UncommittedChanges` (local, as today, with the same text). `ProgramOverlays` takes this one list; one mapping
  `Severity` → CodeMirror severity and gutter icon.
- `ProgramRunState.Blocked` holds diagnostics, not a string; `Runnable(changes)` a `Consequence`.
- Snap and the block editor show the same `Diagnostic`s on blocks where they can locate them (later step).
- Tests: core specs check kind, severity and line of the diagnostics of the existing ~15-line conversion programs; no
  view tests of wording or placement (product rules, documented here).

## Plan

1. Core `MessageText`, `Diagnostic`, `Severity`; reading yields diagnostics; `SourceWarning` and
   `UnsupportedPart` replaced; the core's texts move to the language maps. As implemented: `Diagnostic(kind,
   severity, subject, location: TextRange, message)` in `it.evadid.vm.diagnostics`, made by `Diagnostic.unreadable`,
   `unsupported`, `unknownName` and `redeclared` (severity Error, D1); `ProgramAnalysis.diagnostics`,
   `ProgrammingStateConverter.unsupported` and `ProgramImport.Plan.unsupported` carry them. The location is the
   lines and columns of the module's text (the editors mark columns), not a `PipelineLocation`. The editors still
   show every diagnostic as a warning until step 2; `Consequence` comes with its readers in step 3; the kinds of
   later steps (`RunFailed`, `ReadingChange`, `BehaviorDifference`, `Intrinsic`) and `silent` come with them.
2. The editors underline each diagnostic in its severity (errors red); reading-change gutter notes lose the
   "Sprachwechsel:" prefix; Run follows D7. As implemented: `ProgrammingStateConverter.runnableModule` writes the
   Python a run executes, each part kept as another language's source replaced by a call of `_eva_not_supported`
   (a class by a class whose construction calls it, `RunnableSource`); `ProgramAnalysis.python` is that module, and
   `Left` only when there is no Python form or Python as written cannot be read (it would not start). `ProgramRunState`
   is runnable then, its warning led by "Hält an, wenn erreicht:" with the unreadable, unsupported and unknown names
   at their lines; the console words the raised `EvaNotSupported` with `ProgramExecution-StoppedAt`. The static run (`ProgramRun`) no
   longer refuses a program with unreadable source; its interpreter stops where it reaches it, worded the same. A separate
   `EditorDiagnostics` type was not needed: the editors read `ProgramAnalysis.diagnostics` directly.
3. Tabs, dialogs, notices row and normalize button read `Consequence`. As implemented: `Consequence` replaces
   `TargetConversion` (`ConversionAnalysis.targets`); `Blocked(errors)` holds the conversion's failure as an error
   (`TextRange.unplaced` where it names no place, e.g. Snap) and the parts reading keeps without a shared form,
   minus one that holds the failure's place, in source order. `ProgrammingStateConverter.consequence(source, result)`
   tells a done switch the same way, so the notices row lists what the tab listed: one closed `<details>` line
   ("Nach Python gewechselt – Änderungen: 3"), the changes in the one list format. `EvaConversionTexts.errors` is the
   one format of error lists (blocked tab, language dialog, Run). The rest of this step came with step 4.
4. Preview and import dialog. As implemented: the import dialog lists the parts reading keeps unsupported in the one
   error format (`EvaConversionTexts.errors`: line and reason, the code quoted in the message) instead of
   `line: code`. Previews (sort and turtle steps, the list and sudoku preview) word a run stopped at a part that cannot
   run as the console does (`ProgramExecution-StoppedAt`, `PreviewRuns.problem`), not as the interpreter's English
   text. Normalizing gets the notices row of a switch (D4): one closed line "Normalisiert – Änderungen: n"
   (`EvaEditor-Normalized`) expanding to the changes in the one list format, quoting the code before normalizing;
   the commit button tells Eva through `EvaEditorContext.normalized`. `ProgramRunState` holds facts:
   `Runnable(stops: Vector[Diagnostic], running: Consequence)` and `Blocked(why)` (drafts left, errors, or an
   unavailable analysis); `ProgramRunState.shown` words them once, in the page's language, as the
   `ProgramRunState.Shown` that Run and the green flags bind. Step 4 of [latest results](latest-results.md#plan)
   (one diagnostics list, `LatestResult` in result views) is not part of it: that plan's steps 1 to 3 come first.

## Decisions

- **D1** Unknown names and Java redeclarations are errors. *Agreed.*
- **D2** Messages are language-map entries with arguments (`MessageText`), resolved only by the client
  ([Translations](#translations)). *Agreed.*
- **D3** Silent warnings are invisible unless the setting enables them. *Agreed.*
- **D4** Notices row after an action as one expandable line, kept until closed or the answer changes
  ([Notices row](#notices-row-after-an-action-d4)). *Agreed.*
- **D5** Writing changes of a switch only at the action, not in the gutter. *Agreed.*
- **D6** Normalize is an action that changes code, so it keeps the warning sign with its change list, like every such
  action. *Agreed.*
- **D7** Errors stop a run only where it reaches them: Run converts and runs as far as possible (an unsupported or
  unreadable part raises when reached), is blocked only when nothing can run, and warns with the errors it will stop
  at. Errors stay red in the text; a language switch stays blocked by them, as it rewrites the code. *Agreed.*
