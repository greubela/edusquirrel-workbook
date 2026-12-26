# Program analysis and execution

Programs are handled in two ways, independently of the editor language:

| | Static | Dynamic |
| --- | --- | --- |
| Engine | shared BeExpression (bounded interpreter, no side effects) | Pyodide in the workbook worker |
| Provides | turtle run, called libraries, unknown dependencies, located unsupported source (`warnings`), the program's Python form | console log (output, errors, traced turtle and function calls), network access, real Python semantics |
| Entry point | [`ProgramAnalysis.of`](../../modules/core/shared/src/main/scala/it/evadid/vm/analysis/ProgramAnalysis.scala)`(state, main)`, `worker.programAnalysis` | `worker.runPython` with `PythonTurtleCalls.Traced` |
| Client | [`ProgramAnalyzer`](../../modules/client/src/main/scala/it/evadid/homepage/control/analysis/ProgramAnalyzer.scala) | the answer's trace annotation (below) |

- **Drawings are always static:** previews, step panels, graders, the run card and `StaticTurtleDrawing` read
  `ProgramAnalysis.turtle` (`completedCommands`, as graders compare them); no client component executes a program to
  draw.
- **Console runs come in two kinds**, each an annotation format of its own (`AnnotationFormat.programRuns`,
  [runs](#runs)): the static run (`ProgramRunFormat`, the interpreter on the BeExpression) and the dynamic run
  (`PyodideTraceFormat`, persisted as `ProgramTrace`). A `ProgramRun` logs what the program printed and its calls of
  predefined modules, compactly as `["Forward", 100]` (`ModuleCommand`'s codec), since a drawing may hold thousands
  (`ProgramRunAnnotator.console`). The static run is also the run graders judge: Run, a green flag and graders asking
  for the startup run request one `ProgramRunRequest` (`ProgramRunFormat.canonical`, [execution interface](program-execution-interface.md)) and share its record. In the
  dynamic run Python runs as written, other languages as the Python their BeExpression prints; without a Python form
  `ProgramAnalysis.python` is a `Left` with the reason, which disables Run ([run state](#run-state)).
- **One analysis worker per page** ([`PageWorkers.analysis`](../../modules/client/src/main/scala/it/evadid/homepage/control/singletons/PageWorkers.scala)),
  used by `ProgramAnalyzer.shared` and the flowchart gutter through `SharedWorkerCache` (an `EvaDataCache` with a
  capacity); a stopped worker is replaced on the next request, and results for outdated states are ignored.
- Specs replace `worker.js` with `LocalWorker`.

## Runs

A run may not end, so it is an [annotation](interaction-formats-and-histories.md#annotations) of the answer, one format per kind of
run (programming exercises have both, `ProgramTraceAnnotator.all`):
[`ProgramRunAnnotator`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/ProgramRunAnnotator.scala)
runs it statically on the page, where the interpreter's limits end it, and
[`PyodideTraceAnnotator`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/ProgramTraceAnnotator.scala)
runs it on an isolated worker (`ExecutionContextInformation.isolatedExecution(timeout)`), which
Stop or the `timeout` (default two minutes, recorded as `ExecutionOutcome.TimedOut`) terminates — Pyodide blocks its worker, so nothing
else can stop it.

- Programs run on request and after every change of at least MINOR importance; runs of earlier answers continue and
  are recorded for them. A completed run is recorded once per answer and main; Run reruns only after a stop or a failure of the execution itself; a program error, a time-out or an unrunnable
  program is the answer's result and completes the run ([failures](program-execution-interface.md#failures)).
  At most `maxConcurrentRuns` (3) Pyodide runs run at once; another stops the oldest. Static runs of different
  configurations run side by side; one that cannot run, fails or exceeds the interpreter's limits is recorded as
  completed with the reason (`ProgramRun.failure`), which the console shows as a failure.
- A run starts at a [main method](programming-conversions.md#main-methods): the requested one
  (`AnnotationRequest.Run` with `ProgramEntry.Startup(main)`), else the first (`ProgramTraceAnnotator.entryOf`), passed as
  `ProgramAnalysisRequest.main` (`ProgrammingStateConverter.withEntry`); `ProgramTrace.entry` records it and, with
  several mains, the log starts with a warning naming it.
- The exercise's `FeedbackControl` owns the run; Eva's
  [`ProgrammingExecutionPanel`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/eva/program/ProgrammingExecutionPanel.scala)
  only requests, stops and shows it through
  [`ProgramTraceSource`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/eva/program/ProgramTraceSource.scala).
  One Run runs the kind the user's setting chooses (`FractionalCodeEditorConfig.runner`: statically or in Pyodide,
  on the user's settings page; it applies where the exercise offers both); the console shows that kind's trace, and a green flag runs
  that kind. Once both kinds have a result for the answer, each is a tab (`HtmlTabbedElement`): another tab shows
  its result until the next run (`ProgramTraceSource.view`). A failed run of a program that can run links to the setting. Stop replaces a kind's Run while its run is requested or running. The status answers every request (running, stopped,
  finished, or the unchanged answer's recorded run shown again) and names the executed main method, linked to its
  definition in the editor:

```scala
val feedback = fullInfo.interactions.feedback(exercise)
feedback.getOrCalculateAnnotation(PyodideTraceFormat, force = true) // Run in Pyodide: reuses a completed run of the same answer
feedback.getOrCalculateAnnotation(ProgramRunFormat, force = true, AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(entry.path))))) // a chosen main, statically
feedback.stopAnnotation(PyodideTraceFormat)                         // Stop
val run = fullInfo.interactions.annotationSignal(exercise, ProgramRunFormat, request) // the run of that request, running or recorded
```

## Steps

A Python program also runs line by line, on request only: [`PyodideStepsAnnotator`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/ProgramTraceAnnotator.scala)
runs it as the Pyodide run does (`ProgramTraceAnnotator.runInPyodide`, one worker of its own) with
`RunPythonRequest.steps`, and annotates the answer with its
[`ProgramSteps`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/python/ProgramSteps.scala)
(`ProgramStepsFormat`). Only Python as written runs so (`ProgramTraceAnnotator.runsAsWritten`): other languages run
as printed Python, whose lines are not the student's. Run never records steps: only the console's trace is recorded,
and stepping (about four times slower than a traced run) happens only when the debugger asks for it.

- `PythonConsoleProgram.wrap` adds `sys.settrace` to the traced run: before each line of the program it logs a
  `ProgramLogKind.Step` (the line, the program's calls, outermost first, with their variables as `repr`, module level
  without definitions and modules) into the same ordered log as output, errors and turtle calls. After
  `ProgrammingEditorConfig.debugSteps` steps (default `ProgramSteps.defaultMaxSteps`, 1000) the program stops with an
  error. When the run ends, also by an error, it logs its final state as a last step (`ProgramStep.ended`): at the line
  of the step before it, with the calls the error left or the module's variables.
- `ProgramSteps.of` reads the log: each step holds what running its line logged, so nothing is recorded twice; the
  state before a step derives from the steps before it (`logBefore`; `turtleCommandsBefore` decodes the traced turtle calls with `TurtleCommand.fromCall`, as the
  interpreter decodes a program's calls). A failed run keeps its
  steps up to the error (the annotation's parts) and records the program's error as for the console.

```scala
feedback.getOrCalculateAnnotation(ProgramStepsFormat, force = true) // run line by line
steps.steps(i).frames.last.variables                               // the variables of the call running step i
steps.turtleCommandsBefore(i)                                       // e.g. Vector(Forward(100.0), Left(90.0))
```

### Debugger

Python's Eva tab shows Debug after its mode tabs (Function, Class, UML; the console's Debug opens it too). It switches
the tab's [`DebuggableEditor`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/eva/debug/DebuggableEditor.scala)
from the language editor to the
[`ProgramDebugger`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/eva/debug/ProgramDebugger.scala),
a unit of its own: only the shown one exists, Eva's toolbar and settings follow it, and leaving the editor commits its
drafts as unmounting does. The debugger requests the answer's `ProgramStepsFormat` annotation
(`RequestedAnnotation`, reused for an unchanged answer) and never runs anything itself: the recorded run is the only
reference. A `StepNavigator` moves through it; step k shows the code that ran (`ProgramAnalysis.python`, the line that
runs next marked in CodeMirror), the calls with their variables as a tree table ([design](../lookandfeel/debugger-variables.md)), the console so far
(`ProgrammingExecutionPanel.console`) and the drawing so far (`TurtleStepPanel.scene`). Eva offers it where the page
supplies `EvaEditorEnvironment.steps` (exercises whose annotators record steps); a tab opts in with
`CodeComponentEvaTab(…, debuggable = true)`, so Java and Snap can follow with their own views.

## Run state

Run, the green flags and `EvaEditorContext.runMain` follow one
[`ProgramRunState`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/eva/program/ProgramRunState.scala)
of the answer as a forced commit writes it (`CommitPreview.written`), analysed by `ProgramAnalyzer`:

| State | When | Run and flags |
| --- | --- | --- |
| `Pending` | the forced commit or its analysis is being computed | disabled, no reason |
| `Blocked` | the forced commit leaves drafts (`CommitPreview.leftOnceAnalysed`), or the answer has no Python form or unreadable text (Python, run as written, always has a form) | disabled, greyed out; the reason (definitions left, or located source by line) as console status, tooltip and description |
| `Runnable` | otherwise | enabled; warns only when running converts code (`EvaConversionController.Analysed.running`), listing each change with definition, line and quoted code (`EvaConversionTexts`) |

`ProgramRunState.entry` binds this to Run and the diagram's flags; the gutter flags take it through
`CodeMirrorEditor.RunFlag`.

## Console log

- A run's result carries one ordered log of
  [`ProgramLogEvent`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/python/ProgramLogEvent.scala)s
  (`Output`, `Error`, `Call`); `RunPythonResult.stdout`/`stderr` derive from it. The worker's `PyodideCommandRuntime`
  is its one writer: stream text as it arrives, turtle calls (`Turtle -> forward(100)`) from
  [`PythonConsoleProgram`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/python/PythonConsoleProgram.scala)'s
  stub, and calls of the program's own functions (`square(100)`, `Box -> grow(3)`, `Box(2)`) up to `JobOutput.maxCalls`.
- Entries stream while running as `ExecutionProgress`, sent as recorded (Python blocks the event loop) up to
  `JobOutput.reportsPerWindow` per window; the saved
  [`ProgramTrace`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/python/ProgramTrace.scala) keeps the
  latest `ProgramTrace.maxEntries` and counts the rest.
- A failed run's reason is the program's error (`ProgramTraceAnnotator.failed`): the innermost cause
  (`SerializedException.rootCauseOf`), of a Python traceback only the program's frames and the error
  (`PythonConsoleProgram.programError`); converted languages show the error alone. The full failure is logged by the
  worker.

```
  File "<workbook>", line 11, in <module>
  File "<workbook>", line 10, in main
NameError: name 'my_test' is not defined
```
