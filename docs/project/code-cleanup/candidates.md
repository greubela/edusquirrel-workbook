# Code clean-up: open candidates

Status: **to do**. Larger clean-ups found in passes over core, client and tests that are not done yet; check that a
candidate still holds before starting. Each one breaks the golden rules "one way to do a thing" or "one place per
rule" ([AGENTS.md](../../../AGENTS.md#golden-rules)). Work with its own design lives in its own file under
`docs/project/` and is not repeated here; the cross-cutting findings of the architecture review are in
[architecture review](../architecture-review/open-findings.md), the consolidation of interactions in
[interaction consolidation](../interaction-consolidation.md).

## Concepts with more than one form

- **Places in program text.** `CodeLocation` (module and span) is the shared form, but `snapcode.SyntaxFailure`
  (offset, line, column), `FlowStatement` and `FlowchartGutter.Node` (`vm/conversion/ControlFlow.scala`,
  `vm/analysis`) and `ProgramStep` (`vm/execution/python`) carry bare line numbers without a module.
- **What a library call means per language.** Reading and writing take constants, known unsupported calls, set
  algebra, list functions and removals and Java's `repeat` from the themes. Still by language: `str()` of a text in
  `CallBinding.builtinFunction` (Python reports it, Snap drops it silently for its `join`), Snap's `for each` over a
  value of unknown type in `ParsedProgramBuilder` (both would be flags for one language each) and
  `IntrinsicSpellings.calls`, which lists Python's named functions by a language check. Built-in names are reserved
  on reading (`IntrinsicSpellings.reservedNames`), but only after lowering: Python's lowering still asks whether the
  program defines a called name itself (`PythonToNeutral.ownCallables`) before it reports a known unsupported call.
- **Turtle segments and drawing comparison.** A drawn segment exists as `geometry.Line`, `TurtleGraphic.Movement`,
  `TurtleDrawingComparison.Segment`, the client's `LineToRender` and `RenderedLine`, and a private `Point` in
  `SvgToTurtleProgram`; a drawing as `TurtlePathBuilder` and as `TurtleGraphic`. Two algorithms compare drawings
  (`TurtleDrawingComparison`, `TurtleGradingLogic.compareLines`), line status exists twice (`TurtleLineStatus`, the
  client's `LineResult`), and geometric tolerances from 1e-6 to 1e-12 are spread over seven files. Needs a design.
- **Translatable text.** Messages are `MessageText`, but `ExecutionOutcome` (`Unrunnable`, `Failed`, `TimedOut`) still
  carries string reasons.
- **Validation errors users see.** Core transitions report errors as `Either[String, …]` (mainly `workbook/authoring`
  and `vm/editing`); the workbook editor shows these English sentences as they are (`WorkbookEditorState`), while the
  block editor matches string codes (`BeProgramStructure.validName` returns `Left("taken")` / `Left("invalid")`, read
  by `BlockVariableDialog`). Direction: `MessageText` or an enum for errors a user sees, strings only for technical ones.
- **Tooltips.** Native `title` (about 55 places), the CSS tooltip of `LaminarRenderHelper.createTooltip`
  (`custom-tooltip-target`, `data-tooltip` in `client-components.css`) and own hover boxes
  (`workbook-interactions.css`, the run flags in CodeMirror) look and behave differently; the
  [controls guide](../../lookandfeel/controls-and-layout.md) names no way. Needs a look-and-feel decision first.

- **Converters and codecs in the evacuation module.** `evacuation/core/io` keeps its own framework (`Converter`,
  `Bijection`, `Encoder`, `Decoder`, `IO` and about 20 instances, Base64 among them) beside core's
  `TypeConverter`/`Serializer` and the upickle codecs; Base64 is also written in `LoadedFile` and the browser helpers.
  Direction: keep only what compression and sprite maps really need, on core's converters.
- **Two evacuation engines with parallel strategies.** The grid simulation (`evacuationGrid`, `EvacuationStrategy`)
  and the flow simulation (`evacuationFlow`, `FlowStrategy`/`EvacuationFlowStrategy`) each define a
  `ClosestGoalStrategy` and a `MultipleGoalStrategy` and their own routing map (`RoutingMap`, `FlowRoutingMap`). Both
  simulations stay; their shared strategies could be one, which needs a design.
- **The evacuation workbook's own building blocks.** `CreateEvacuationWorkbook` writes its boxes and texts with its own
  helpers (`t`, `lc`, `show`, `box`) instead of `NativeEditionFactory`, like the other transcribed editions. Its texts
  live in `digitalWorkbooks` with an `evacuation` prefix, partly shared with the evacuation editors (the tabs' cards),
  so moving them to an own map group needs sorting them first; its element IDs would change.

## Styles

- **Line heights without a scale.** The sheets set about 15 different line heights (1 to 2, a few in px); a scale like
  the spacing scale (for example 1.2, 1.4, 1.6) needs a look-and-feel decision first. (Font sizes, families and
  weights: `generic/typography.css`.)

## Client

- **Evacuation grid editor.** The legacy grid editor classes (`editor/evacuation/grid/…`, `ScenarioEditorMode`,
  `ScenarioPlayerMode`) still hold mutable `var` state and commented-out code; whether they stay at all is open.

- **Legacy evacuation code.** `DefaultFloors` except the sports halls (`dfSportsHall40` is the evacuation workbook's
  sports hall, `dfSportsHall120` the same hall with 120 people), the example graphs, pathfinding and the straight-line strategy have no caller on any page. They stay until the
  evacuation test workbook has taken over what it still needs from them; then they go.

## Tests

- `MonksWorkbookSpec` (with a local `drawing`), `SessionFileJourneySpec`, `TurtleJsxGraphRendererSpec`,
  `ProgrammingStateSerializationSpec` and the specs that read a `BeProgram` or pipeline result directly still read
  `turtleCommandExecutionInfo.completedCommands` by hand; the shared helper is `ProgramFixtures.drawing`.
- `TurtleCommandExecutionInfoSpec`, `SemanticConsistencySpec` and the client's `DataExerciseRenderersSpec` still wrap
  Java statements in a class of their own; the shared form is `ProgramFixtures.javaMain`/`javaMainSource`.
