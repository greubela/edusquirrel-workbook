# Evacuation workbook: simulators and editors

The workbook reuses the existing simulators instead of a new engine. Teaching assumptions of its layouts:
[evacuation workbook](../../lookandfeel/workbooks/evacuation.md); the verified sports-hall scenario still to come:
[migration inventory](../../project/digital-workbook-migration.md#evacuation-the-original-sports-hall).

The evacuationGrid engine lives in `it.evadid.evacuation.evacuationGrid` (core), with its browser parts in
`homepage.webElements.editor.evacuation.grid`, and at
<https://evadid.it/eva2/>. Workbook editors reuse its construction and playback
facilities (`ScenarioEditorMode`, its canvas floor map and sprite selection, player, strategies, movement rules) with injected local state; they must not change the standalone
application's global state. A saved floor (`EvacuationFloorPlan`) is evacuationGrid's scenario
string; evacuationGrid's floor model (`EvaFloorMap`, `FloorMapIO`) and sprite map definitions
(`SpriteMapDefinitions`) live in the shared core, so that answers are decoded and
validated without the browser. `EvaScenarioEditor` edits a `Var[EvaFloorMap]` with evacuationGrid's
layout (main canvas, extension/removal controls, sprite selection); `ScenarioEditor`
binds it to the answer and adds evacuationGrid's "Scenario as String" with its presets. The
workbook ships evacuationGrid's images for the `default16` and `topdown32` sprite maps in
`resources/workbookresources/evacuation/evacuationGrid/`.

The flow network (`evacuationFlow`, the original EVA1: routers holding people, exits,
connections with a width and a travel time; `modules/core/shared/.../evacuation/evacuationFlow/`)
is the `EvacuationFlowInteraction`. Its answer is an `EvacuationFlowScenario`: the graph, the
size of its drawing area and an optional background image. How it evacuates is not part of the
answer: each strategy (closest goal, multiple goals 30 %/50 %) is its own
`EvacuationFlowResult` annotation (`EvacuationFlowAnnotator`, request
`AnnotationRequest.SimulateFlow`), which the player shows for the chosen strategy and requests
when none is recorded; a grader can ask whether a result of a strategy exists. Its line opens
`EvacuationFlowEditor` and `EvacuationFlowPlayer` beside a preview. It is in the test workbook
only. The grid automaton (`evacuationGrid`, the original EVA2) keeps its algorithm, strategies,
configuration and scenario cache in core; only its standalone page and canvas controls stay in
the client.

Animation state is transient. Runs have finite budgets and retain
explicit evacuated, blocked or step-limit outcomes. A blocked run must not be
plotted as a successful evacuation. Later layout edits do not rewrite earlier
measurements or predictions.
