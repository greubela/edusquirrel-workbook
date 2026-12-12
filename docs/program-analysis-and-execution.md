# Program analysis and execution

Programs are handled in two ways, independently of the editor language:

| | Static | Dynamic |
| --- | --- | --- |
| Engine | shared BeExpression (bounded interpreter, no side effects) | Pyodide in the workbook worker |
| Provides | turtle run, called libraries, unknown dependencies, located unsupported source (`warnings`), the program's Python form | console log (output, errors, traced turtle and function calls), network access, real Python semantics |
| Entry point | [`ProgramAnalysis.of`](../modules/core/shared/src/main/scala/it/evadid/vm/analysis/ProgramAnalysis.scala)`(state, main)`, `worker.programAnalysis` | `worker.runPython` with `PythonTurtleCalls.Traced` |
| Client | [`ProgramAnalyzer`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/EvaEditor/program/ProgramAnalyzer.scala) | the answer's trace annotation (below) |

- **Drawings are always static:** previews, step panels, graders, the run card and `StaticTurtleDrawing` read
  `ProgramAnalysis.turtle` (`completedCommands`, as graders compare them); no client component executes a program to
  draw.
- **Console runs are always dynamic:** Python runs as written, other languages as the Python their BeExpression prints;
  without a Python form `ProgramAnalysis.python` is a `Left` with the reason, which disables Run ([run state](#run-state)).
- **One analysis worker per page** ([`SharedWorker.analysis`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/EvaEditor/worker/SharedWorker.scala)),
  used by `ProgramAnalyzer.shared` and the flowchart gutter through `SharedWorkerCache` (an `AsyncDataCache` with a
  capacity); a stopped worker is replaced on the next request, and results for outdated states are ignored.
- Specs replace `worker.js` with `LocalWorker`.

## Runs

A run may not end, so it is an [annotation](interaction-format.md#annotations) of the answer:
[`ProgramTraceAnnotator`](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/ProgramTraceAnnotator.scala)
converts and runs the program on an isolated worker (`ExecutionContextInformation.isolatedExecution(timeout)`), which
Stop or the `timeout` (default two minutes, recorded as a failure) terminates — Pyodide blocks its worker, so nothing
else can stop it.

- Programs run on request and after every change of at least MINOR importance; runs of earlier answers continue and
  are recorded for them. A completed run is recorded once per answer and main; Run reruns only after a stop or failure.
  At most `maxConcurrentRuns` (3) run at once; another stops the oldest.
- A run starts at a [main method](programming-conversions.md#main-methods): the requested one
  (`AnnotationRequest.RunMain`), else the first (`ProgramTraceAnnotator.mainToRun`), passed as
  `ProgramAnalysisRequest.main` (`ProgrammingStateConverter.withEntry`); `ProgramTrace.main` records it and, with
  several mains, the log starts with a warning naming it.
- The exercise's `FeedbackControl` owns the run; Eva's
  [`ProgrammingExecutionPanel`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/EvaEditor/program/ProgrammingExecutionPanel.scala)
  only requests, stops and shows it through
  [`ProgramTraceSource`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/EvaEditor/program/ProgramTraceSource.scala).
  Stop takes Run's place while a run is requested or running, since a run ends by itself only at its time limit
  (`ProgramTraceAnnotator.defaultTimeout`, 2 minutes). Its status answers every request: running, stopped, finished
  (with or without output) and, when Run reuses the unchanged answer's recorded run, that it shows it again
  (`ProgramTraceSource.requested` is later than the record). It names the executed main method (`Main.main()`),
  whose class and method select their definition in the editor (`EvaEditor.showLanguage`):

```scala
val feedback = fullInfo.interactions.feedback(exercise)
feedback.getOrCalculateAnnotation(ProgramTraceFormat, force = true) // Run: reuses a completed run of the same answer
feedback.getOrCalculateAnnotation(ProgramTraceFormat, force = true, AnnotationRequest.RunMain(entry.path)) // a chosen main
feedback.stopAnnotation(ProgramTraceFormat)                         // Stop
val trace = fullInfo.interactions.annotationSignal(exercise, ProgramTraceFormat) // running parts, else recorded
```

## Run state

Run, the green flags and `EvaEditorContext.runMain` follow one
[`ProgramRunState`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/EvaEditor/program/ProgramRunState.scala)
of the answer as a forced commit writes it (`CommitPreview.written`), analysed by `ProgramAnalyzer`:

| State | When | Run and flags |
| --- | --- | --- |
| `Pending` | the forced commit or its analysis is being computed | disabled, no reason |
| `Blocked` | the forced commit leaves drafts (`CommitPreview.leftOnceAnalysed`), or the answer has no Python form or unreadable text (Python, run as written, always has a form) | disabled, greyed out; the reason (definitions left, or located source by line) as console status, tooltip and description |
| `Runnable` | otherwise | enabled; warns only when running converts code (`EvaConversionController.Analysed.running`), listing each change with definition, line and quoted code (`EvaConversionTexts`) |

`ProgramRunState.entry` binds this to Run and the diagram's flags (`title`, `aria-describedby`, warning icon), the
gutter flags get it from `CodeMirrorEditor.RunFlag` (`aria-description`); all carry the `run-entry` class
(`homepage/css/editors.css`). Example console text: «Dieses Programm kann mit dem gemeinsamen Programmiermodell derzeit
nicht ausgeführt werden.» • «Zeile 3: „turtle.forward(“ kann nicht gelesen werden: …».

## Console log

- A run's result carries one ordered log of
  [`ProgramLogEvent`](../modules/core/shared/src/main/scala/it/evadid/vm/simulation/python/ProgramLogEvent.scala)s
  (`Output`, `Error`, `Call`); `RunPythonResult.stdout`/`stderr` derive from it. The worker's `PyodideCommandRuntime`
  is its one writer: stream text as it arrives, turtle calls (`Turtle -> forward(100)`) from
  [`PythonConsoleProgram`](../modules/core/shared/src/main/scala/it/evadid/vm/simulation/python/PythonConsoleProgram.scala)'s
  stub, and calls of the program's own functions (`square(100)`, `Box -> grow(3)`, `Box(2)`) up to `JobOutput.maxCalls`.
- Entries stream while running as `ExecutionProgress`, sent as recorded (Python blocks the event loop) up to
  `JobOutput.reportsPerWindow` per window; the saved
  [`ProgramTrace`](../modules/core/shared/src/main/scala/it/evadid/vm/simulation/python/ProgramTrace.scala) keeps the
  latest `ProgramTrace.maxEntries` and counts the rest. The console shows output in ink, errors red, calls light grey.
- A failed run's reason is the program's error (`ProgramTraceAnnotator.failed`): the innermost cause
  (`SerializedException.rootCauseOf`), of a Python traceback only the program's frames and the error
  (`PythonConsoleProgram.programError`); converted languages show the error alone. The full failure is logged by the
  worker.

```
  File "<workbook>", line 11, in <module>
  File "<workbook>", line 10, in main
NameError: name 'my_test' is not defined
```
