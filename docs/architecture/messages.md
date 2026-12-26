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
enum DiagnosticKind { case Unreadable, Unsupported, UnknownName, Redeclared, Redefined }   // literal persisted names
final case class Diagnostic(kind: DiagnosticKind, severity: Severity, subject: String, location: TextRange,
    message: MessageText)

// core: it.evadid.vm.conversion.ConversionAnalysis
enum Consequence { case Blocked(errors: Vector[Diagnostic]); case Unchanged; case Changes(changes: Vector[ConversionChange]) }
```

`location` is lines and columns of the module's text (`TextRange`; `TextRange.unplaced` where a failure names no place,
e.g. Snap). Reading changes (`i++` → `i = i + 1`), behavior differences (with `BehaviorDifference.silent`) and
intrinsics come from `ConversionAnalysis`.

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
| Unsupported reason | `Message-Reason<UnsupportedReason.id>` | `Message-ReasonInheritance`: Vererbung (eine Klasse, die von einer anderen erbt) hat keine gemeinsame Form. |
| Pattern | `Message-Pattern-<PatternId>` | `Message-Pattern-java-increment`: _ wird zu _. |
| Behavior difference | `Message-Difference-<BehaviorDifferenceId>` | `Message-Difference-java-int-division-overflow`: Division zweier unbekannter Variablen: … |
| Normalized passage | `Message-NormalizedChanged`, `…Added`, `…LeftOut`, `…Spacing` | Geändert: _ |
| Pipeline step | `Message-Step-<PipelineStepId>` | |

```scala
// core, where reading finds an unsupported statement
Diagnostic.unsupported(subject = "class Dog extends Animal", UnsupportedReason.Inheritance, location)
// message = MessageText(MessageText.entryId("Unsupported"),
//   Vector(MessageArg.Code(subject), MessageArg.Text(UnsupportedReason.Inheritance.text)))
// UnsupportedReason.text = MessageText(MessageText.entryId(s"Reason$id")), entries named literally

// client: the one resolver, used by every view (EvaEditorLabels.messages)
texts.map(found => (message: MessageText) => message.in(found))   // fills the `_` places in order, recursively
```

- `MessageText.in(text)` fills the template's places, in English order for every language, with the texts `text` finds; it never chooses a language. Only the
  client calls it, with the current language's texts (`EvaEditorLabels.messages`, the same language-map lookup and
  fallback as every other label), so missing translations fall back like any label, and texts can be changed in the
  JSON maps without touching Scala.
- `PipelineDiagnostic`, `PipelineStepInfo`, `BehaviorDifference`, `ConversionChange` and `Consequence.Blocked` carry
  `MessageText`. `PipelineDiagnostic.text` (for logs and exceptions) is the language-free `MessageText.technical`: the
  entry's id with its arguments, so core reads no map.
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
- The editors read `ProgramAnalysis.diagnostics` directly, add unreadable drafts as `Unreadable` errors from
  `UncommittedChanges`, and map `Severity` to one CodeMirror severity and gutter icon.
- Core specs check kind, severity and line of the diagnostics of the ~15-line conversion programs; wording and
  placement are product rules, documented in [look and feel](../lookandfeel/messages.md), not tested.

## Open

- A run's runtime error, reading changes, behavior differences and intrinsics are not yet `Diagnostic` kinds; they
  keep their own types in `ConversionAnalysis` and the latest result.
- Snap and the block editor do not yet show diagnostics on blocks.
- One diagnostics list with `LatestResult` in the result views is step 4 of [latest results](../project/latest-results-while-typing.md#plan).
