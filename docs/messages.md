# Messages: diagnostics and consequences (design)

Status: **proposal, not implemented.** Open decisions are marked **(D?)** and listed at the end.

Errors, warnings, silent warnings, "not supported", language-switch changes and normalization hints are produced in
several places today and shown in several forms. This design gives them one model, one source per fact and one rule
for where each appears and how it is worded. It extends [latest results and diagnostics](latest-results.md), whose
severity rule it keeps: **an error stops running, a warning does not.**

## Today

| Fact | Produced by | Shown as |
| --- | --- | --- |
| Unreadable / unsupported / unknown name / redeclared | `ProgramAnalysis.warnings` (`SourceWarning`) | underline, severity *warning*; texts from language maps, reason matched by its **English text** (`UnsupportedReason.of`) |
| Unreadable drafts | `UncommittedChanges.unreadable` (client) | underline, severity *error*, a second text for the same fact |
| Reading changes (`i++` → `i = i + 1`) | `ConversionAnalysis.reading` | gutter warning sign "Sprachwechsel: …", diagram notes |
| Behavior differences, silent or not | `ConversionAnalysis.differences` | gutter warning sign; silent ones only with the setting (filtered in `UncommittedMarks`) |
| Intrinsics | `ConversionAnalysis.intrinsics` | gutter info sign |
| What switching to *L* does | `ConversionAnalysis.targets` | tab tooltip (disabled / warned), language dialog |
| What a switch did | the switch's own `PipelineResult.notices` (a **second** computation) | red or yellow box in the toolbar's notices row |
| Switch failure | `EvaConversionFailure` | notices row **and** error underline |
| What running converts | `Analysed.running` | warning icon and tooltip on Run and green flags |
| Why it cannot run | `ProgramRunState.Blocked`, re-formatting `SourceWarning`s itself | disabled Run, tooltip |
| Normalization | `ConversionAnalysis.normalization` | commit button "Normalisieren" with warning icon, tooltip |
| Unsupported parts of an import | `UnsupportedPart` | import dialog, `line: label` without reason |
| Preview cannot run | hard-coded English string in `ProgramDataPreview` | preview |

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
enum Severity { case Error, Warning, Info }   // Error: does not run; Warning: runs, matters; Info: neither

final case class Diagnostic(kind: DiagnosticKind, severity: Severity, silent: Boolean,
    location: Option[PipelineLocation], path: Option[StructurePath], subject: String,
    message: LanguageMap[HumanLanguage])

enum DiagnosticKind {                  // literal persisted names, as elsewhere
  case Unreadable, Unsupported(reason: UnsupportedReason), UnknownName, Redeclared,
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
  | ReadingChange, BehaviorDifference | Warning (`silent` from `BehaviorDifference.silent`) |
  | Intrinsic | Info |

- **"Not supported rather than strange"** becomes a closed rule: every construct is supported with the language's
  behavior, supported with a `BehaviorDifference` (warning), or `Unsupported` (error: it neither runs nor converts).
  There is no fourth "partly supported" state, and no unsupported construct runs.
- **One source per fact.** Reading (`ProgrammingStateConverter`) yields the diagnostics of a state once;
  `UnsupportedPart`, `SourceWarning` and the unsupported case of `TargetConversion.Blocked` are derived from or replaced
  by it. `Consequence.Blocked` *references* the state's error diagnostics instead of re-wording them.
- **One translation mechanism.** Messages are `LanguageMap`s made where they arise (`PipelineMessage`, as patterns and
  behavior differences already are) **(D2)**. `UnsupportedReason` carries its translations; lookup by English text goes.

## Where each appears

| Place | Shows | Never shows |
| --- | --- | --- |
| **Text** (underline + gutter sign) | Diagnostics of the shown state: Error red, Warning yellow, Info neutral; silent warnings only with the setting **(D3)**. After a short pause while typing ([latest results](latest-results.md#ux)). | Consequences of actions not taken |
| **Action** (tab, Run, green flag, commit/normalize button) | Its `Consequence`: disabled with the errors when blocked, warning icon with the changes, nothing when unchanged. Tooltip and accessible description carry the same list. | Diagnostics unrelated to the action |
| **Dialog** | Questions before an action that rewrites the answer (language dialog, pseudo answer, import): the same `Consequence` as the action shows. | Ongoing state of the code |
| **Notices row** (toolbar) | Only the outcome of an action the student just took: a failed switch, or a switch/normalize that changed code **(D4)**. Dismissible; gone when the answer changes. | Diagnostics, questions already shown as dialog |
| **Result views** (console, preview, debugger) | `LatestResult.Outdated(reason)` with the first error. | Their own copy of a message |

Consequences per action:

- **Run**: errors → blocked; else the reading changes running relies on. These are the same `ReadingChange`
  warnings the text shows, so "Sprachwechsel: …" gutter notes become plain warnings without the prefix.
- **Switch to L**: errors → blocked; else what reading *and writing L* change. Writing changes appear only here, not
  in the gutter **(D5)**. The notices row after the switch uses the same function on the switch's result
  (`ConversionAnalysis.target`), not `PipelineResult.notices`.
- **Normalize**: the `Normalization` changes; the button keeps its own icon instead of the warning sign, as
  normalizing is an offer, not a problem **(D6)**.

## Wording

One formatter (client, `MessageTexts`) for every list item, replacing the four:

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

1. Core `Diagnostic`, `Severity`, `Consequence`; reading yields diagnostics; `SourceWarning` and `UnsupportedPart`
   replaced; `UnsupportedReason` translated in core.
2. `EditorDiagnostics` and `MessageTexts` in the client; gutter, underline and Run read them.
3. Tabs, dialogs, notices row and normalize button read `Consequence`.
4. Preview and import dialog; together with step 4 of [latest results](latest-results.md#plan).

## Open decisions

- **D1** Unknown names and Java redeclarations: error (do not run) or warning (run as today)? Proposal: error, since
  Java rejects a redeclaration and an unknown name fails at run time anyway.
- **D2** Translations in core (`LanguageMap`, as patterns already are) or keys into the language maps? Proposal: core.
- **D3** Silent warnings: keep the setting, or show them in the gutter on hover only? Proposal: keep the setting.
- **D4** Notices row after a successful switch with changes: keep (dismissible) or drop, since the tab tooltip and
  dialog already listed them? Proposal: keep, one line with a count, list on expand.
- **D5** Writing changes of a switch only at the action, not in the gutter. Proposal: yes.
- **D6** Normalize button without the warning sign. Proposal: yes.
