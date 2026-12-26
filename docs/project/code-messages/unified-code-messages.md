# Unified messages about code

Status: **design**, open for approval. Nothing here is implemented.

[Messages](../../architecture/messages.md) defines one model for what is said about code (`Diagnostic`) and one
translation mechanism (`MessageText`). Three parts of the code base do not follow it yet: messages have four models,
places in the text have several forms, and reasons for "not supported" travel as English sentences. This design
finishes the model so that every message about code is one `Diagnostic` at one kind of place with a typed reason.

## Current state

### Four models for a message

| Model | Where | Place | Severity | Text |
| --- | --- | --- | --- | --- |
| `Diagnostic` | `vm/diagnostics/Diagnostic.scala`: reading (`ReadingDiagnostics`, `UnsupportedCode`), `Consequence.Blocked` | `TextRange` | `Severity` | `MessageText` |
| `PipelineDiagnostic` | `vm/conversion/layer/PipelineResult.scala`: every pipeline step; becomes `ConversionChange` | `Option[PipelineLocation]`, plus `ProgrammingConversionError` (line, column, span) | none (`PipelineDiagnosticKind`) | `MessageText` |
| `BeInfo` | `vm/types/BeInfo.scala`: `staticInformationExpression.syntaxErrors` of ~10 `BeExpression` classes | none | own taxonomy (`SyntaxError`, `RuntimeError`, `WarningType`) | English `LanguageMap.universalMap` |
| `CodeMirrorEditor.Diagnostic` | client: built from all of the above and from `UncommittedChanges` | line, end line, CodeMirror characters | `String` | `String` |

- `BeInfo` has one reader, the feedback demo (`ultrichdemo/rules/VmStaticRules.checkSyntaxErrors`). Its type checks
  (condition not boolean, missing argument, negative repeat count) reach no editor.
- A step's failure is converted to a `Diagnostic` by hand in three places (`ConversionAnalysis.error`,
  `UnsupportedCode.of`, `ReadingDiagnostics.bound`); a failure's kind exists twice (`ProgrammingConversionKind`,
  `DiagnosticKind`).
- The editor's gutter is filled from four sources with four mappings (`CodeMirrorEditor.mark` twice,
  `UncommittedMarks.unreadable`/`clashing`, `UncommittedMarks.notes`).

### Places in the text

| Form | Holds | Used for |
| --- | --- | --- |
| `SourceSpan(start, end, startLine, endLine)` | offsets and lines | syntax trees, neutral tree (`origin: Option[SourceSpan]`, 19 node types), binder |
| `Origin.Source(module, span)` | module and span | syntax trees of the frontends |
| `PipelineLocation(module: Option[ModuleId], span)` | module where known | pipeline diagnostics, `ConversionChange`, `IntrinsicLine` |
| `TextRange(startLine, startColumn, endLine, endColumn)` | lines and columns, no module | `Diagnostic`; `TextRange.unplaced = (0,0,0,0)` stands for "no place" |
| `ProgrammingConversionError(line, column, span)` | all optional | conversion failures; `ConversionAnalysis.error` builds a `TextRange` from it |
| `SourceDiff.Position(offset, line, column)` | one point | uncommitted drafts (`UncommittedChanges.unreadable`, `clashing`) |
| bare `line: Int` | a line | run steps, flowchart gutter, Python source facts, run flags |

`TextRange.unplaced` breaks the absence rule of [AGENTS.md](../../../AGENTS.md#golden-rules). Only
`Origin`/`PipelineLocation` know the module; the neutral tree and the binder keep only spans, and
`ConversionAnalysis.located` assumes "the only text module" for them.

### Reasons for "not supported"

`UnsupportedReason` (15 cases) states each reason as an English sentence (`english`); the syntax trees, the neutral tree
(`NeutralStatement.Unsupported.reason`, `NeutralExpression.Unsupported.reason`) and `BeExpressionUnsupported.reason` carry
that sentence as `String`, and `UnsupportedReason.of` finds the case again by comparing texts. About 40 further reasons
are free sentences (`JavaToNeutral`, `PythonToNeutral`, `CallBinding`, `ParsedProgramBuilder`, `SnapBlockLowering`), and
12 failures throw `ProgrammingConversionException.unsupported("…")`. These find no case and are shown in English in
every language (`MessageText.Untranslated`). Changing a sentence of a case silently loses its translation.

## Proposed model

```scala
// core: it.evadid.vm.diagnostics
final case class CodeLocation(module: ModuleId, span: SourceSpan)   // replaces PipelineLocation, TextRange, the error's line/column

final case class Diagnostic(kind: DiagnosticKind, severity: Severity, subject: String,
    location: Option[CodeLocation], message: MessageText)

enum DiagnosticKind {
  case Unreadable
  case Unsupported(reason: UnsupportedReason)
  case UnknownName, Redeclared, Redefined
  case ReadingChange(pattern: PatternId)                          // a relevant applied pattern (PipelineDiagnosticKind.AppliedPattern)
  case BehaviorDifference(difference: BehaviorDifferenceId, silent: Boolean)
  case Loss                                                       // what a written language cannot hold
  case Notice                                                     // any other message of a step
}

enum UnsupportedReason {                                          // the one register of reasons, typed from where they arise
  case Inheritance, NestedFunctions, …
  case OperatorNotSupported(symbol: String)                       // reasons with arguments carry them
  case ArgumentCount(call: String, expected: Int, received: Int)
  …
  def text: MessageText                                           // Message-Reason<Name> with the arguments
}
```

- **One message type.** Pipeline steps report `Diagnostic`s; `StepDiagnostics(step, Vector[Diagnostic])` attributes
  them to their step. `PipelineDiagnostic`, `PipelineDiagnosticKind`, `PipelineLocation`, `TextRange`,
  `ProgrammingConversionError` and `ProgrammingConversionKind` go. `ProgrammingConversionException` carries the
  `Diagnostic` (and stays an exception for the throwing readers); a failed step keeps its `cause` beside it.
  `ConversionChange` becomes the step, layer and definition path around a `Diagnostic`.
- **Severity at the source**, by the constructors on `Diagnostic` and the table in
  [messages](../../architecture/messages.md#model): reading changes and behavior differences become `Warning` kinds, as
  that guide already plans.
- **Places are offsets.** Lines and columns are derived where they are shown, by `SourceLines` from the module text the
  analysis read; the client already maps analysed lines to shown ones (`UncommittedMarks.shownLine`). No place is
  `None` (Snap, a failure of several modules).
- **Reasons are typed from where they arise.** Syntax trees, neutral tree and `BeExpressionUnsupported` carry
  `UnsupportedReason`, not `String`; `english` and `UnsupportedReason.of` go. Only genuine technical failures (an
  exception of a parser or of the platform) remain `MessageText.Untranslated`.
- **One mapping in the client.** `CodeMirrorEditor.Diagnostic` keeps only what CodeMirror needs and takes `Severity`;
  one function maps a `Diagnostic` and its text to it. `UncommittedChanges` reports its unreadable and clashing drafts
  as `Diagnostic`s, as [messages](../../architecture/messages.md#architecture-and-tests) describes.
- **`BeInfo` and `syntaxErrors` go.** The feedback demo checks the program with `ProgramAnalysis.diagnostics` instead.

### Out of scope

- A run's runtime error (`ExecutionOutcome.Failed(message: String)`) belongs to
  [unified program execution](../program-execution/unified-program-execution.md); it can become a `Diagnostic` there.
- Line-only positions (run steps, flowchart gutter, Python source facts, run flags) are no messages and come as lines
  from Python's trace; they stay `Int`.
- `IntrinsicLine` is information about meaning, not a message; it keeps its type and moves to `CodeLocation`.
- The feedback demo's own `RuleSeverity`/`DecisionLayer.Severity`.

## Decisions

Open: D1 to D4 below, each with a recommendation.

- **D1 – Scope of `Diagnostic`.** (a) every message of a step is a `Diagnostic` (recommended); (b) keep
  `PipelineDiagnostic` as the steps' internal log and convert it to `Diagnostic` in one function at the analysis
  boundary.
- **D2 – Place.** (a) `CodeLocation(module, span)` with a required module, the neutral tree and the binder carrying it
  (recommended); (b) the same with `module: Option[ModuleId]`, as `PipelineLocation` today.
- **D3 – Reasons.** (a) typed `UnsupportedReason` with parameterized cases (recommended); (b) each reason a `MessageText`
  made where it arises, no enum.
- **D4 – `BeInfo`.** (a) remove it, the feedback demo uses `ProgramAnalysis.diagnostics` (recommended); (b) turn its
  checks into `Diagnostic` kinds shown in the editors.

## Plan

One pull request, in this order (each step compiles and keeps the core suite green):

1. `UnsupportedReason` typed and carried by the trees; new `Message-Reason…` entries in all four language maps.
2. `CodeLocation` replaces `PipelineLocation` and `TextRange`; the neutral tree and binder carry it.
3. `Diagnostic` replaces `PipelineDiagnostic` and `ProgrammingConversionError`; `ConversionChange` wraps it.
4. Client: one mapping to CodeMirror; `UncommittedChanges` reports `Diagnostic`s.
5. `BeInfo` and `syntaxErrors` removed; feedback demo switched.
6. [Messages](../../architecture/messages.md) updated to the new state; this file removed.
