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
validated without the browser. `EvaFloorEditing` edits a floor answer with evacuationGrid's parts: the main canvas,
the extension/removal controls and sprite selection, and the "Scenario as String" with its presets; `ScenarioEditor`
and `EvacuationSimulationEditor` show them. A tile dragged from the sprite selection onto the floor is placed where it is dropped, as
choosing it and clicking there would (`EvaWebCanvas.tileDrag`). The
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
`EvacuationFlowSimulator` (building with `EvacuationFlowEditing`, playing with `EvacuationFlowPlayer`) beside a preview. It is in the test workbook
only. The grid automaton (`evacuationGrid`, the original EVA2) keeps its algorithm, strategies,
configuration and scenario cache in core; only its standalone page and canvas controls stay in
the client.

Both simulators also have a page of their own: `homepage/editor/evacuation-grid/` and
`homepage/editor/evacuation-flow/` ([`SiteEditor`](../../../modules/core/shared/src/main/scala/it/evadid/workbook/content/SiteRoute.scala)).
Without a query a page shows the whole simulator on its free answer, an interaction of the hidden
`CreateEvacuationEditorWorkbook`; `?mode=build` or `?mode=simulate` (`SimulatorMode`) shows only building or only
simulating that same answer, so what is built in one is simulated in the other. A mode is part of the address, not a
setting, so that a link always shows what it names. With `?workbook=<id>&exercise=<id>` the page shows that exercise
beside its task instead ([`SingleExercise`](../../../modules/core/shared/src/main/scala/it/evadid/workbook/content/SingleExercise.scala)):
floor and simulation exercises on the grid page, flow exercises on the flow page; the exercise decides what it shows, so
`mode` does not apply to it.

Every simulator editor shows only its drawing area on the left; its controls are side tabs (`EvacuationTab`): Edit
(the tools and the selection), Scenario (presets, reset, import and export as text), Simulate (preparing a run from the
answer as it is then, playing it, the strategy, measurements) and Help (the task's rules and explanations), then the
settings. Each tab groups its controls in cards like the task tab (`EvacuationTab.card`, captioned inputs as a table with
`EvacuationTab.fields`). A mode shows only its tabs: building Edit and Scenario, simulating Simulate. A change of the answer returns
the drawing area to building. Playback speed, whether the flow player starts over and the preferred flow strategy are
the user's settings (`UserConfig.evacuationConfig`, `EditorSettings.Evacuation`), changed on the settings page or in the
settings tab; neighbourhood and walking speed belong to the simulation's answer.

Animation state is transient. Runs have finite budgets and retain
explicit evacuated, blocked or step-limit outcomes. A blocked run must not be
plotted as a successful evacuation. Later layout edits do not rewrite earlier
measurements or predictions.
