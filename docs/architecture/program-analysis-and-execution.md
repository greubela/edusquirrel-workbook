# Program analysis and execution

Programs are handled in two ways, independently of the editor language:

| | Static | Dynamic |
| --- | --- | --- |
| Engine | shared BeExpression (bounded interpreter, no side effects) | Pyodide in the workbook worker |
| Provides | turtle run, called libraries, unknown dependencies, located unsupported source (`warnings`), the program's Python form | console log (output, errors, traced turtle and function calls), network access, real Python semantics |
| Entry point | [`ProgramAnalysis.of`](../../modules/core/shared/src/main/scala/it/evadid/vm/analysis/ProgramAnalysis.scala)`(state, main)`, `worker.programAnalysis` | `worker.runProgram` ([execution interface](program-execution-interface.md#engines)) |
| Client | [`ProgramForms`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/forms/ProgramForms.scala) ([below](#a-program-in-another-form)) | the answer's trace annotation (below) |

- **Previews draw statically:** previews, step panels, the run card and `StaticTurtleDrawing` show the analysis's
  startup run, `ProgramAnalysis.run` (`completedCommands`); no client component executes a program to draw. Graders
  judge the drawing of their own run (`ProgramRunRequest.graded`: Pyodide on the page's shared worker where it can
  run the request, else the interpreter), so the drawing a preview shows and the one a verdict judges may come from
  different engines. The comparison of a recreate-shape exercise ("actual vs. target") also shows the static drawing:
  it is there at once with each change, without waiting for a run.
- **Console runs are one annotation format** (`ProgramRunFormat`, [runs](#runs)), whose request names the engine
  (`ProgramRunRequest.engine`: the interpreter on the BeExpression, Pyodide, or Pyodide else static); every run records
  a `ProgramRunRecord` with a typed log, whose module calls are stored compactly as `["Forward", 100]`
  (`ModuleCommand`'s codec), since a drawing may hold thousands. Equal requests share one record
  (`ProgramRunFormat.canonical`, [execution interface](program-execution-interface.md#requests)); the static startup
  run is the analysis's own. In the
  dynamic run Python runs as written, each module a file of its own, other languages as the Python their BeExpression prints; without a Python form
  `ProgramAnalysis.python` is a `Left` with the reason, which disables Run ([run state](#run-state)).
- Specs replace `worker.js` with `LocalWorker`.

## A program in another form

Whoever needs a program in another form asks [`ProgramForms`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/forms/ProgramForms.scala)
(core), the one place for it. Every answer is a `Future` of data and comes from one worker job; equal requests share it
and the latest results are kept (`EvaDataCache`).

| Form | Request | Last step in the client |
| --- | --- | --- |
| code in a language, from the program's start or whole | `code`, a `ShownCode` (source, or a Snap project's XML) | `CodeView`; Snap draws the blocks' image ([deferred previews](deferred-previews.md)) |
| what it draws | `drawing`, a `TurtleScene` | `TurtleJsxGraphRenderer` |
| its drawing, or a run's, against a target | `comparison`, verdict and scenes | `CompareShapePreview`, `RecreateShapeGrader` |
| its run | `run`, an `ExecutionOutcome` ([runs](#runs)) | previews, graders, Eva |
| facts without running it | `analysis`, `conversion`, `flowchart` | editors, Run, language tabs |

- **Nothing is computed because a workbook opens.** Workbooks hold their programs as written
  (`ProgrammingStateTextBased.single`, unread), and a form is made when a view asks for it. A starting program stays in the
  language it is written in: previews show it in the workbook's language, and Eva converts it on opening
  ([language](eva-editor.md)).
- **Comparing happens in the worker, on two finished drawings**: a preview compares the program's analyzed drawing, a
  grader the drawing of the answer's recorded run. Equal drawings are one comparison, so both show one
  verdict. Crossing lines make it slow: 1,600 lines of a spiral over each other took 20 s in a development build. Its
  answer, 610 KB of JSON, takes about 50 ms to write in the worker and 30 ms to read on the page.
- **The jobs are written once** (`ProgramFormCommands.execution`): the workers run them, and the page itself only where
  no worker answers: none can be loaded or its answer cannot be read (`ExecutionClientChain`). A job that failed, ran
  out of time or was interrupted by another's time-out is not repeated there, as the page would block for as long. Each
  job stands alone: the forms of one program share its analysis in `ProgramForms`, whose drawing and comparison send
  the drawn commands, not the program, so no worker interprets a program twice.
- The page's shared workers make them side by side, each job on the first free one
  ([`PageWorkers.programForms`](../../modules/client/src/main/scala/it/evadid/homepage/control/singletons/PageWorkers.scala),
  [worker backend](worker-execution-backend.md)); a stopped worker is replaced on the next request. Results for
  outdated states are ignored (`LoadableSignals`).
- Graded runs use the same shared workers, those that take Python
  ([`ProgramWorkers.shared`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/forms/ProgramWorkers.scala));
  a learner's run gets a worker of its own (`ProgramWorkers.isolated`), as it can block its worker until Stop. A learner's run is recorded with the answer
  and is therefore an annotation, not a request here.

## Runs

A run may not end, so it is an [annotation](interaction-formats-and-histories.md#annotations) of the answer
(`ProgramTraceAnnotator.all`, with the exercise's inputs for the learner's own runs):
[`ProgramRunAnnotator`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/ProgramRunAnnotator.scala)
runs a static request on the page, where the interpreter's limits end it, and a Pyodide request
([`ProgramTraceAnnotator.runInPyodide`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/ProgramTraceAnnotator.scala))
on the worker its `ProgramStop` names: the learner's runs on an isolated worker
(`ProgramWorkers.isolated`), which Stop or the request's `ExecutionLimits.maxSeconds` (default
two minutes, recorded as `ExecutionOutcome.TimedOut`) terminates; graders' and sample solutions' runs on the page's
shared workers that take Python, which keep Pyodide loaded and are replaced after `ExecutionLimits.shared`'s ten seconds
([worker backend](worker-execution-backend.md)). Pyodide blocks its worker, so nothing else can stop a run.

- Programs run on request and after every change of at least MINOR importance; runs of earlier answers continue and
  are recorded for them. A completed run is recorded once per answer and main; Run reruns only after a stop or a failure of the execution itself; a program error, a time-out or an unrunnable
  program is the answer's result and completes the run ([failures](program-execution-interface.md#failures)).
  Runs of different requests (another main, steps) run side by side; at most `maxConcurrentRuns` (3) Pyodide runs run
  at once (static runs need no worker and are not counted), and another stops the oldest. A static run that cannot run, fails or exceeds the interpreter's limits is
  recorded as completed with that outcome, which the console shows as a failure.
- A run starts at a [main method](programming-conversions.md#main-methods): the requested one
  (`AnnotationRequest.Run` with `ProgramEntry.Startup(main)`), else the first, as `RunnableProgram` resolves it; the
  record's request names it and, with several mains, the log starts with a warning naming it
  (`RunnableProgram.startNotes`).
- The exercise's `FeedbackControl` owns the run; Eva's
  [`ProgrammingExecutionPanel`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/eva/program/ProgrammingExecutionPanel.scala)
  only requests, stops and shows it through
  [`ProgramTraceSource`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/eva/program/ProgramTraceSource.scala).
  One Run runs by the engine the user's setting chooses (`FractionalCodeEditorConfig.runner`, a `ProgramEngine`:
  statically, in Pyodide, or in Pyodide else statically, on the user's settings page); the console shows that engine's
  trace, and a green flag and the run after a change use it. A failed run of a program that can run links to the setting. Stop replaces a kind's Run while its run is requested or running. The status answers every request (running, stopped,
  finished, or the unchanged answer's recorded run shown again) and names the executed main method, linked to its
  definition in the editor:

```scala
val feedback = fullInfo.interactions.feedback(exercise)
val inPyodide = AnnotationRequest.Run(ProgramRunRequest(recordCalls = true, engine = ProgramEngine.Pyodide))
feedback.getOrCalculateAnnotation(ProgramRunFormat, force = true, inPyodide) // Run in Pyodide: reuses a completed run of the same answer
feedback.getOrCalculateAnnotation(ProgramRunFormat, force = true, AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(entry.path))))) // a chosen main, statically
feedback.stopAnnotation(ProgramRunFormat, inPyodide)                         // Stop
val run = fullInfo.interactions.annotationSignal(exercise, ProgramRunFormat, request) // the run of that request, running or recorded
```

## Steps

A Python program also runs line by line, on request only: the debugger's request records steps
(`ProgramRecording.Steps`, [`SteppedRuns`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/eva/debug/SteppedRuns.scala)),
which Pyodide runs as any request and records as `ProgramRunRecord.Stepped`. Only Python as written runs so
(`ProgramTraceAnnotator.runsAsWritten`): other languages run as printed Python, whose lines are not the student's. Run
never records steps, and stepping (about four times slower than a traced run) happens only when the debugger asks.

- The [Python runtime](program-execution-interface.md#one-python-runtime) traces each line of a stepped run: before
  each line of the program it logs a step (the file and line, the program's calls, outermost first, with their variables as
  `repr`, module level without definitions and modules) into the same ordered log as output, errors and module calls.
  After the request's `ExecutionLimits.maxRecordedSteps` (`ProgrammingEditorConfig.debugSteps`, default 1000) the
  program stops as `LimitExceeded`. When the run ends, also by an error, it logs its final state as a last step (`ProgramStep.ended`): at the line
  of the step before it, with the calls the error left or the module's variables.
- Each step holds what running its line logged, so nothing is recorded twice; the state before a step derives from
  the steps before it (`logBefore`, `turtleCommandsBefore`). A failed run keeps its steps up to the error (the
  annotation's parts) and records the program's error as for the console.

```scala
feedback.getOrCalculateAnnotation(ProgramRunFormat, force = true, AnnotationRequest.Run(steppedRuns.request)) // run line by line, in Pyodide
stepped.steps(i).frames.last.variables                               // the variables of the call running step i
stepped.turtleCommandsBefore(i)                                      // e.g. Vector(Forward(100.0), Left(90.0))
```

### Debugger

Python's Eva tab shows Debug after its mode tabs (Function, Class, UML; the console's Debug opens it too). It switches
the tab's [`EditorViews`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/eva/EditorViews.scala)
from the language editor to the
[`ProgramDebugger`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/eva/debug/ProgramDebugger.scala),
a unit of its own: only the shown one exists, Eva's toolbar and settings follow it, and leaving the editor commits its
drafts as unmounting does. The debugger requests the answer's stepped run (`SteppedRuns`, a `RequestedAnnotation`,
reused for an unchanged answer) and never runs anything itself: the recorded run is the only
reference. A `StepNavigator` moves through it; step k shows the code that ran (`ProgramAnalysis.python`, the line that
runs next marked in CodeMirror; a program of several files shows a tab per file, the tab of the file whose line runs
next marked and chosen at each step, while a tab or a picked call shows another file until the next step), the calls with their variables as a tree table ([design](../lookandfeel/debugger-variables.md)), the console so far
(`ProgrammingExecutionPanel.console`) and the drawing so far (`TurtleStepPanel.scene`). Eva offers it where the page
supplies `EvaEditorEnvironment.steps` (exercises that run in Pyodide); a tab opts in with
`CodeComponentEvaTab(…, runnable = true)`, so Java and Snap can follow with their own views.

### Live mode

Beside Debug, Python's Eva tab shows Live (beta): the class diagram with an object bench, after BlueJ
([design](../lookandfeel/live-mode.md)). There is no running program behind it. **The clicked lines are the state:**
every action is one line of Python in a script (`abc = Konto("Ada")`, `abc.einzahlen(3)`), and what the bench shows is
the end state of running the answer followed by the script, anew after every click.

- [`LiveProgram(answer, script)`](../../modules/core/shared/src/main/scala/it/evadid/vm/live/LiveProgram.scala) in core
  joins the two `ProgrammingState`s to one program (`state`): the answer's modules, its main where the text does not
  call it, then the script as a module of its own. It offers what a class or an object can do (`creation`,
  `staticCalls`, `callsOn`: public methods without properties, inherited ones by class). A `LiveCall` writes its line.
- `LiveState.of(run)` reads the end state (`ProgramRecording.End`): an object is a global whose value is an instance of
  one of the program's classes (`StepVariable.instance`: class and identity, so a field can point to the card of the
  object it holds and two names of one object are recognised). It also knows every name in use (`ProgramStep.names`), so a new object never
  hides a function, an import or a built-in (`freeName`: a taken `abc` becomes `abc2`).
- [`LiveProgress`](../../modules/core/shared/src/main/scala/it/evadid/vm/live/LiveProgress.scala) is where the mode is:
  the program, its last run, the click being tried and the last one refused, changed only by its transitions. A line
  whose run does not complete is reported and not added.
- [`LiveSession`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/eva/live/LiveSession.scala)
  holds that progress beside the answer, which it never changes, and starts the runs. Eva keeps it while the reader looks
  at other views, so a running click still arrives, and resets it when the editor closes.
- Since every click repeats all lines, a run must repeat itself: random numbers are seeded once per session
  (`LiveProgram.request`). The runs go through `EvaEditorEnvironment.runProgram`
  (`ProgramForms.run`), so they are never part of the answer's record, on the shared worker
  (`ProgramStop.Limits`): a worker of its own would load Python at every click. An endless loop ends there after
  `ExecutionLimits.shared`'s time and is reported as a refused line.

The live mode is Python's only.

## Run state

Run, the green flags and `EvaEditorContext.runMain` follow one
[`ProgramRunState`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/eva/program/ProgramRunState.scala)
of the answer as a forced commit writes it (`CommitPreview.written`), analysed by `ProgramForms.analysis`:

| State | When | Run and flags |
| --- | --- | --- |
| `Pending` | the forced commit or its analysis is being computed | disabled, no reason |
| `Blocked` | the forced commit leaves drafts (`CommitPreview.leftOnceAnalysed`), or the answer has no Python form or unreadable text (Python, run as written, always has a form) | disabled, greyed out; the reason (definitions left, or located source by line) as console status, tooltip and description |
| `Runnable` | otherwise | enabled; warns only when running converts code (`EvaConversionController.Analysed.running`), listing each change with definition, line and quoted code (`EvaConversionTexts`) |

`ProgramRunState.entry` binds this to Run and the diagram's flags; the gutter flags take it through
`CodeMirrorEditor.RunFlag`.

## Console log

- A Pyodide run's result carries one ordered log of `ProgramLogEvent`s; `RunPythonResult.stdout`/`stderr` derive from
  it. The worker's `PyodideCommandRuntime` is its one writer: stream text as it arrives, the recording stubs' module
  calls ([execution interface](program-execution-interface.md#engines)), and calls of the program's own functions
  (`square(100)`, `Box -> grow(3)`, `Box(2)`) when the request traces them (`ProgramRunRequest.recordCalls`), every
  one: the run's limits stop the run instead (`ExecutionLimits.maxCommands`, `maxCalls`).
- Entries stream while running as `ExecutionProgress`, sent as recorded (Python blocks the event loop) up to
  `JobOutput.reportsPerWindow` per window; the record's `ProgramLog` keeps every entry.
- A failed run's reason is the program's error (`ProgramTraceAnnotator.failed`): the innermost cause
  (`SerializedException.rootCauseOf`), of a Python traceback only the program's frames and the error
  (`PythonConsoleProgram.programError`); converted languages show the error alone. The full failure is logged by the
  worker.

```
  File "<workbook>", line 11, in <module>
  File "<workbook>", line 10, in main
NameError: name 'my_test' is not defined
```
