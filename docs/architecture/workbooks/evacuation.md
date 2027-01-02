# Evacuation workbook: simulators and editors

The workbook reuses the existing simulators instead of a new engine. Teaching assumptions of its layouts:
[evacuation workbook](../../lookandfeel/workbooks/evacuation.md); the source's sports hall:
[migration inventory](../../project/digital-workbook-migration.md#evacuation-the-original-sports-hall).

The evacuationGrid engine lives in `it.evadid.evacuation.evacuationGrid` (core), with its browser parts in
`homepage.webElements.editor.evacuation.grid`, and at
<https://evadid.it/eva2/>. Workbook editors reuse its construction and playback
facilities (`ScenarioEditorMode`, its canvas floor map and sprite selection, strategies, movement rules) with injected local state; they must not change the standalone
application's global state. A saved floor (`EvacuationFloorPlan`) is evacuationGrid's scenario
string; evacuationGrid's floor model (`EvaFloorMap`, `FloorMapIO`) and sprite map definitions
(`SpriteMapDefinitions`) live in the shared core, so that answers are decoded and
validated without the browser. The scenario string and evacuationFlow's exported graph texts (`EvaFlowGraphText`, JSON
or Base64) are core `Serializer`s built from `ByteFields` and `ByteCompression` (`core.util.io.binary`);
`EvacuationTextsSnapshotSpec` holds them to the texts saved floors and exports were written in.
`EvaFloorEditing` edits a floor answer with evacuationGrid's parts: the main canvas,
the extension/removal controls, the selection of tiles to place, and the "Scenario as String" with its presets;
`ScenarioEditor` and `EvacuationSimulationEditor` show them. A tile dragged from the selection with `PointerDrag` and
released over the floor is placed by the floor canvas's own click at that point, as choosing it and clicking there would. The
workbook ships the images of all evacuationGrid's sprite maps (`SpriteMapResourceIdentifier`) in
`resources/workbookresources/evacuation/evacuationGrid/`. A floor's tiles are its layout's (`SpriteMapDefinitions`), so an
answer names its layout's sprite map from `EvacuationFloorPlan.spriteMaps`, and `EvaFloorCanvas` draws it in any sprite map
of that layout: the one chosen in the user's `EvacuationEditorConfig`, else the largest that fits the area's width.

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

Every simulator editor renders only its drawing area itself, with the modes as tabs above it (`EvacuationTab.modes`:
the shared `EditorModes` of `editor/controls` over `SimulatorMode`, an editor shell as Eva's (`EditorAppearance.shell`); a `mode` from the address or the task leaves one mode
and no tabs). Its controls are side tabs (`EvacuationTab`), each belonging to one `SimulatorMode`, built from the shared
side tab controls (`SideTabControls`: titled cards, captioned fields, choices, toolbars); `Editor.sideTabs` is a signal, so the side panel shows
the chosen mode's tabs (how they look: [evacuation look and feel](../../lookandfeel/workbooks/evacuation.md#simulator-pages)).
Choosing Simulate runs the answer as it is; a change of the floor or its settings while simulating runs it again. A grid
run is an annotation of the answer (`EvacuationGridAnnotator`, `EvacuationGridRunFormat`) holding what it measures. The
history does not record it, as it is derived; the runs a learner records for comparison are part of the answer. Its
simulation is kept per floor and neighbourhood (`EvacuationRun`), so the annotation and the player share it; the editor plays its movement steps with the shared
[`StepPlayer`](../editor-building-blocks.md#stepplayer) (`EvacuationRun.floorAfter`) and lets a run be recorded once it was shown to
its end, also while it plays over again. Both
simulators' simulations start in a later task (`NextTask`), so that the editor first shows that it is computing.
Playback speed, whether a run starts over at its end and the preferred flow strategy are the user's settings
(`UserConfig.evacuationConfig`, `EditorSettings.Evacuation`), changed on the settings page or in the
settings tab; neighbourhood and walking speed belong to the simulation's answer.

Animation state is transient. A grid run stops after `EvacuationExperiment.maxSteps` steps and retains an
explicit evacuated, blocked or step-limit outcome; grids have no size limit. The closest-goal strategy finds every
cell's shortest ways to its closest exits in one breadth-first search from all exits (`RoutingMap.toClosestExits`), so
its cost does not grow with the number of exit cells. A blocked run must not be
plotted as a successful evacuation. Later layout edits do not rewrite earlier
measurements or predictions.

The grid editors' presets include real buildings at 0.5 m per tile (`EvacuationBuildings`): thin walls between the
tiles (the sprite map's border tiles) and exits a few metres behind the doors.

## Open

- **Runs in a Web Worker.** A grid run is computed in the page's thread, so a large building freezes the page for
  seconds while it runs. The editor shows "Computing the evacuation …" before that, which only lets the page draw before it
  freezes; a run that does not block the page needs a Web Worker, with the floor and the result
  serialized across.
