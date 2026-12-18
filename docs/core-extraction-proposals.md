# Shared-core boundaries and follow-up work

Already shared: SQL clause operations ([`SqlBlocks`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/sqlblocks/SqlBlocks.scala),
`vm.conversion.sqlblocks`). They take strings and return immutable results; their tests run on JVM and Scala.js, while
editors and presentation stay in the client. What a Python submission does (imports, bindings, functions, calls,
loops, collections) is read once, from its parsed tree, through
[`PythonSourceFacts`](../modules/core/shared/src/main/scala/it/evadid/vm/analysis/PythonSourceFacts.scala).

The Python feedback demo (`it.evadid.homepage.ultrichdemo`: its static rules, ML router and feedback orchestration) is
stand-alone and stays in the client; it may use core and workbook code, never the reverse, so it is no extraction
candidate. Turtle assessment has moved to core:

## Done: turtle assessment in core

[`TurtleGradingLogic`](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/programmingExerciseTurtle/TurtleGradingLogic.scala)
holds the limits (comparable command types, tracing and comparison work, display range), the coverage
tolerance and the verdict: `checked` accepts a drawing or names its `TurtleDrawingProblem`, `assess` compares within the
limits, and `gradingStatus` is the verdict every grader, hint and preview uses (a drawing beyond the limits is
incorrect). Problems are `Message-TurtleDrawing*` language-map entries ([messages](messages.md#translations)).
The client's [`TurtleDrawingScenes`](../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/interactionRenderer/turtleStitch/TurtleDrawingScenes.scala)
only builds the boards' scenes from core's results; the scene records stay in the client.

## Exclusions

Compression algorithms and experiment models already live in shared `workbook.interactions.compression`; moving `CompressionActivitiesEditor` would mostly move DOM events and Laminar bindings. `WorkbookUserDataAnalyzer` primarily reads client session/control state and triggers downloads. Those are poor whole-file candidates. Snap's native runtime, Pyodide loading and CodeMirror lifecycle belong outside shared core: their browser adapters should remain in the client or workers.
