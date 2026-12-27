# Code clean-up: open candidates

Status: **to do**. Larger clean-ups found in passes over core, client and tests that are not done yet; check that a
candidate still holds before starting. Each one breaks the golden rules "one way to do a thing" or "one place per
rule" ([AGENTS.md](../../../AGENTS.md#golden-rules)). Work with its own design lives in its own directory under
`docs/project/` (feedback on an answer: [answer-feedback](../answer-feedback/answer-feedback.md)) and is not repeated
here.

## Concepts with more than one form

- **Places in program text.** `CodeLocation` (module and span) is the shared form, but `snapcode.SyntaxFailure`
  (offset, line, column), `FlowStatement` and `FlowchartGutter.Node` (`vm/conversion/ControlFlow.scala`,
  `vm/analysis`) and `ProgramStep` (`vm/execution/python`) carry bare line numbers without a module.
- **What a library call means per language.** `IntrinsicSpellings` and its themes are meant to be the one table of how
  Java and Python write a shared function, yet `binding/CallBinding.scala` and `binding/ParsedProgramBuilder.scala`
  still decide about 14 cases by `language == Python` / `language == Java` (Python's `remove`, `pop`, `issubset`,
  `str()`, `len` on text, Java's `String.repeat`, `this` vs `self`), and `IntrinsicSpellings.unsupportedCall` keeps
  hard-coded sets. Direction: these cases become theme entries; spellings such as the self reference become a property
  of the language or its writer.
- **Turtle segments and drawing comparison.** A drawn segment exists as `geometry.Line`, `TurtleGraphic.Movement`,
  `TurtleDrawingComparison.Segment`, the client's `LineToRender` and `RenderedLine`, and a private `Point` in
  `SvgToTurtleProgram`; a drawing as `TurtlePathBuilder` and as `TurtleGraphic`. Two algorithms compare drawings
  (`TurtleDrawingComparison`, `TurtleGradingLogic.compareLines`), line status exists twice (`TurtleLineStatus`, the
  client's `LineResult`), and geometric tolerances from 1e-6 to 1e-12 are spread over seven files. Needs a design.
- **Translatable text.** Messages are `MessageText`; beyond what [answer-feedback](../answer-feedback/answer-feedback.md)
  changes, `GradingStatus.TestError` and `ScaffoldingStatus.ScaffoldingError` carry plain strings,
  `ScaffoldingFeedback` a `LanguageMap`, and `ExecutionOutcome` (`Unrunnable`, `Failed`, `TimedOut`) string reasons.
- **Validation errors users see.** Core transitions report errors as `Either[String, …]` (mainly `workbook/authoring`
  and `vm/editing`); the workbook editor shows these English sentences as they are (`WorkbookEditorState`), while the
  block editor matches string codes (`BeProgramStructure.validName` returns `Left("taken")` / `Left("invalid")`, read
  by `BlockVariableDialog`). Direction: `MessageText` or an enum for errors a user sees, strings only for technical ones.
- **Tooltips.** Native `title` (about 55 places), the CSS tooltip of `LaminarRenderHelper.createTooltip`
  (`custom-tooltip-target`, `data-tooltip` in `client-components.css`) and own hover boxes
  (`workbook-interactions.css`, the run flags in CodeMirror) look and behave differently; the
  [controls guide](../../lookandfeel/controls-and-layout.md) names no way. Needs a look-and-feel decision first.

- **Asynchronous values.** Core keeps a family of its own for values that load (`state/async`: `AsyncData`,
  `AsyncDataState`, `AsyncValue`, `AsyncFuture`, `AsyncState`, `FailureInfo`), bridged by `ObservableValue.toAsync`
  and `StateHelper`; its only consumer outside the bridge is `HtmlImageElement`. Everything else loads through `Future`s,
  `EvaDataCache` and signals. Direction: move images to that way and remove the family.

## Untyped conventions

- **Identifiers as strings.** Elements use `ElementId`; workbook, section and user ids are still `String`
  (`WorkbookDraft`, `SyncContext`, `UsageContext`, server `AccountRows`).
- **Flowchart kinds.** `FlowStatement.kind`, `FlowchartGutter.Node.kind`, `Edge.kind` and `FlowLine.kind` are strings
  ("process", "decision", "loop", …).
- **CodeMirror language.** The facade takes the language as a string defaulting to "python";
  `CodeMirrorRuntime.isPython` treats every language not in its list as Python.
- **File extension twice.** `AppLanguage.ProgrammingLanguage` and `SourceKind` both state "py", "java" and "xml".
- **`println` beside the logger.** About 30 calls in main code, most in `CreatePlantworkshopWorkbook`, the evacuation
  routing, `LibraryStubs`, `FlowchartGutter` and `WebWorkerBackendServer`.

## Client

- **Evacuation grid editor.** The legacy grid editor (`editor/evacuation/grid/…`, `EvaControl`, `ProgramState`) still
  holds mutable `var` state, commented-out code and controllers no page uses; whether it stays at all is open.

## Tests

- Specs that define a local `drawing` (`MonksWorkbookSpec`, `OverloadedMethodsSpec`) and those that read a
  `BeProgram` or pipeline result directly still read `turtleCommandExecutionInfo.completedCommands` by hand; the shared
  helper is `ProgramFixtures.drawing`.
