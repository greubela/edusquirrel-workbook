# Shared-core boundaries and follow-up work

Already shared: SQL clause operations ([`SqlBlocks`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/sqlblocks/SqlBlocks.scala),
`vm.conversion.sqlblocks`). They take strings and return immutable results; their tests run on JVM and Scala.js, while
editors and presentation stay in the client. What a Python submission does (imports, bindings, functions, calls,
loops, collections) is read once, from its parsed tree, through
[`PythonSourceFacts`](../modules/core/shared/src/main/scala/it/evadid/vm/analysis/PythonSourceFacts.scala).

The Python feedback demo (`it.evadid.homepage.ultrichdemo`: its static rules, ML router and feedback orchestration) is
stand-alone and stays in the client; it may use core and workbook code, never the reverse, so it is no extraction
candidate. One further extraction is proposed:

## Proposed: turtle assessment and scene data

[`TurtleDrawingGrading`](../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/interactionRenderer/turtleStitch/TurtleDrawingGrading.scala) validates commands, applies resource limits and compares drawings. Its sole client dependency is the scene representation and builder nested in [`TurtleJsxGraphRenderer`](../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/interactionRenderer/turtleStitch/TurtleJsxGraphRenderer.scala).

The nested scene records (`LineResult`, `RenderedLine`, `RenderedAngle`, `Scene`, `LineToRender`) and the
`buildScene`/geometry helpers use only shared types and hold no JSXGraph handles, callbacks or reactive values. Extract
them first; assessment can then move with them, returning a core result plus scene data and reusing the core comparison
rather than a new grader. Board lifecycle, preload, hover handlers, `Signal`/`Var` state, DOM errors and `angleSector`
(it includes the renderer's Y-axis inversion) stay in the client. Test limits and assessment in core and keep a small
browser test for the drawing adapter; this is not a whole-file move.

## Recommended order and exclusions

Separate turtle assessment from display data first.

Compression algorithms and experiment models already live in shared `workbook.interactions.compression`; moving `CompressionActivitiesEditor` would mostly move DOM events and Laminar bindings. `WorkbookUserDataAnalyzer` primarily reads client session/control state and triggers downloads. Those are poor whole-file candidates. Snap's native runtime, Pyodide loading and CodeMirror lifecycle belong outside shared core: their browser adapters should remain in the client or workers.
