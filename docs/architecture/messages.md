# Messages: diagnostics and consequences

Errors, warnings, silent warnings, "not supported", language-switch changes and normalization hints have one model, one
source per fact and one rule for where each appears and how it is worded ([where and how](../lookandfeel/messages.md)). It extends
[latest results and diagnostics](../project/latest-results-while-typing.md), whose severity rule it keeps: **an error stops running where it
is reached, a warning does not** (D7). Code comments and tests cite the rules by their labels (D1, D7 here; D4 in
[where and how](../lookandfeel/messages.md#notices-row-after-an-action)).

## Model

Two kinds of messages, kept apart because they answer different questions:

1. **Diagnostic** – *what is true of this code?* Belongs to a state and a place in its text.
2. **Consequence** – *what would this action do?* Belongs to an action on a state: run, switch to a language,
   normalize, convert a pseudo answer, import.

```scala
// core: it.evadid.vm.diagnostics
enum Severity { case Error, Warning, Info }   // Error: stops a run where reached, does not convert; Warning: runs, matters; Info: neither
enum DiagnosticKind {                          // literal persisted names
  case Unreadable, UnknownName, Redeclared, Redefined, Loss, Notice
  case RuntimeError                             // where a run stopped with an error, as its traceback names it
  case Unsupported(reason: UnsupportedReason)
  case AppliedPattern(pattern: PatternId, relevant: Boolean)
  case BehaviorDifference(difference: BehaviorDifferenceId, silent: Boolean)
  case CodeSmell(rule: CodeSmell)               // a rule of style or risk, with the severity the rule gives
}
final case class CodeLocation(module: ModuleId, span: SourceSpan)
final case class Diagnostic(kind: DiagnosticKind, severity: Severity, subject: String, location: Option[CodeLocation],
    message: MessageText)

// core: it.evadid.vm.conversion.ConversionAnalysis
final case class ConversionChange(layer: PipelineLayer, step: PipelineStepId, diagnostic: Diagnostic, path: Option[StructurePath])
enum Consequence { case Blocked(errors: Vector[Diagnostic]); case Unchanged; case Changes(changes: Vector[ConversionChange]) }
```

Every message about code is a `Diagnostic`: what reading finds (`ProgramAnalysis`), what each pipeline step reports or
fails with (`StepResult`, `PipelineResult`; `ProgrammingConversionException` wraps the diagnostic for the readers that
throw), the changes `ConversionAnalysis` lists (`ConversionChange` adds step, layer and definition path) and the errors
of an editor's drafts (`UncommittedChanges`). The constructors on `Diagnostic` (`unreadable`, `unsupported`,
`appliedPattern`, `loss`, `failure`, …) give each kind its severity. `location` is an offset span of the module text
that was read; lines and columns are derived where they are shown (`SourceLines`). A diagnostic of no place (Snap, a
failure of several modules) has none. An unsupported construct's `UnsupportedReason` is typed from where it arises, in
the syntax trees, the neutral tree and `BeExpressionUnsupported`. Intrinsics come from `ConversionAnalysis` as
information.

- **Severity is decided where the fact arises** (reader, converter, run), never by a view:

  | Fact | Severity |
  | --- | --- |
  | Unreadable, Unsupported, a run's runtime error | Error |
  | UnknownName, Redeclared (Java rejects it) | Error (D1) |
  | Redefined | Warning (the program runs with the later definition) |
  | Reading change, behavior difference | Warning (silent where `BehaviorDifference.silent`) |
  | Intrinsic | Info |

- **"Not supported rather than strange"** is a closed rule: every construct is supported with the language's
  behavior, supported with a `BehaviorDifference` (warning), or `Unsupported` (error: it does not convert, and a run
  stops when it reaches it). There is no "partly supported" state: nothing unsupported runs, but everything before it
  does.
- **One source per fact.** Reading (`ProgrammingStateConverter`) yields the diagnostics of a state once
  (`ProgramAnalysis.diagnostics`, `ProgrammingStateConverter.unsupported`, `ProgramImport.Plan.unsupported`);
  `Consequence.Blocked` *references* the state's error diagnostics instead of re-wording them.
- **One translation mechanism**: a message is a language-map entry with arguments (`MessageText`, see
  [Translations](#translations)), made where it arises and put into words only by the client.

## Translations

One mechanism, the language maps: core names a text by its entry and arguments (`MessageText`); only the client turns
it into words. Core holds no translated strings and matches no English text back to a reason.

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

Entries live in the `interactionEditor` maps under one key, `Message` (`MessageText.entryId`), named after the
existing literal ids, so there is no second naming scheme:

| What | Entry | Example (`map-de.json`) |
| --- | --- | --- |
| Diagnostic kind | `Message-<kind>` | `Message-Unsupported`: „_“ ist gültiger Code, wird hier aber nicht unterstützt: _ |
| Unsupported reason | `Message-Reason<UnsupportedReason.id>` | `Message-ReasonOneSuperclass`: Eine Klasse kann nur von einer Klasse erben, die mit ihrem Namen dasteht. |
| Pattern | `Message-Pattern-<PatternId>` | `Message-Pattern-java-increment`: _ wird zu _. |
| Behavior difference | `Message-Difference-<BehaviorDifferenceId>` | `Message-Difference-java-int-division-overflow`: Division zweier unbekannter Variablen: … |
| Normalized passage | `Message-NormalizedChanged`, `…Added`, `…LeftOut`, `…Spacing` | Geändert: _ |
| Pipeline step | `Message-Step-<PipelineStepId>` | |
| Workbook editor refusal | `Message-WorkbookEdit-<WorkbookEditProblem case>` | `Message-WorkbookEdit-IdTaken`: Die ID _ ist schon vergeben. |

```scala
// core, where reading finds an unsupported statement
Diagnostic.unsupported(subject = "class Dog(Animal, Pet)", UnsupportedReason.OneSuperclass, location)
// message = MessageText(MessageText.entryId("Unsupported"),
//   Vector(MessageArg.Code(subject), MessageArg.Text(UnsupportedReason.OneSuperclass.text)))
// UnsupportedReason.text = MessageText(MessageText.entryId(s"Reason$id")), entries named literally

// client: the one resolver, used by every view (EvaEditorLabels.messages)
texts.map(found => (message: MessageText) => message.in(found))   // fills the `_` places in order, recursively
```

- `MessageText.in(text)` fills the template's places, in English order for every language, with the texts `text` finds; it never chooses a language. Only the
  client calls it, with the current language's texts (`EvaEditorLabels.messages`, the same language-map lookup and
  fallback as every other label), so missing translations fall back like any label, and texts can be changed in the
  JSON maps without touching Scala.
- `Diagnostic`, `PipelineStepInfo` and `BehaviorDifference` carry `MessageText`. `Diagnostic.text` (for logs and
  exceptions) is the language-free `MessageText.technical`: the entry's id with its arguments, so core reads no map.
  Only genuine technical failures (an exception of a parser or of the platform) and code as it is written (`move()`, the
  caption of a robot's step) are `MessageText.Untranslated`.
- A client spec checks that every `MessageText` id core can produce has an English entry, extending the existing label
  check (ids are named literally so that it finds them).

## Running past errors (D7)

`ProgrammingStateConverter.runnableModule` writes the Python a run executes; each part kept as another language's
source is replaced by a call of `_eva_not_supported` (a class by a class whose construction calls it,
`RunnableSource`). `ProgramAnalysis.python` is that module, `Left` only when there is no Python form or Python as
written cannot be read. The console words the raised `EvaNotSupported` with `ProgramExecution-StoppedAt`; the static
run (`ProgramRun`) and previews (`PreviewRuns.problem`) word a stop the same way. `ProgramRunState` holds facts:
`Runnable(stops: Vector[Diagnostic], running: Consequence)` and `Blocked(why)` (drafts left, errors, or an unavailable
analysis); `ProgramRunState.shown` words them once, in the page's language, as the `ProgramRunState.Shown` that Run and
the green flags bind.

## Architecture and tests

- Core computes diagnostics with the analysis the worker already runs (`ProgramAnalysis` and `ConversionAnalysis` share
  reading); `ConversionAnalysis` holds consequences (`targets`, `normalization`, run changes).
- The editors read `ProgramAnalysis.diagnostics` directly, add the errors of their drafts from `UncommittedChanges`
  (unreadable code, a class named like another) and a failed language switch, and map each diagnostic with the text it
  is located in to a CodeMirror mark by one function (`CodeMirrorEditor.mark`), its `Severity` to one CodeMirror
  severity and gutter icon.
- Core specs check kind, severity and line of the diagnostics of the ~15-line conversion programs; wording and
  placement are product rules, documented in [look and feel](../lookandfeel/messages.md), not tested.

## Open

- A run's runtime error (`ExecutionOutcome.Failed`) and intrinsics are not yet `Diagnostic`s.
- Snap and the block editor do not yet show diagnostics on blocks.
- One diagnostics list with `LatestResult` in the result views is step 4 of [latest results](../project/latest-results-while-typing.md#plan).
