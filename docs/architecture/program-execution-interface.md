# One interface for program executions

The workbook runs a student's program with two engines: the static interpreter on the program's BeExpression
([`ProgramRunAnnotator`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/ProgramRunAnnotator.scala),
the "simulator") and Pyodide on an isolated worker
([`PyodideTraceAnnotator`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/ProgramTraceAnnotator.scala)).
Unit tests drive the program through a Python harness
([`ProgrammingTestRunner`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/unittest/ProgrammingTestRunner.scala)).
Every run differs from another only along three axes:

| Axis | Values | Chosen by |
| --- | --- | --- |
| **Engine** | static, Pyodide | the annotation format, one per engine (`ProgramRunFormat`, `PyodideTraceFormat`) |
| **Steps** | without, or each line with the program's calls and variables | the request (`ProgramRunRequest.recordSteps`) |
| **Driver** | the program's own entry, or a unit test calling entries | the request (`AnnotationRequest.Run` or `RunTest`) |

Every run also records what it called, as a `ProgramEntry`.

## Types (`it.evadid.vm.execution`)

- **`ProgramEntry`**: where a run starts. `Startup(main: Option[StructurePath])` runs the program from its start, at
  main method `main`. `Call(function: FunctionReference, arguments: Seq[ProgramValue])` calls a function after the
  startup code. `ProgramEntry.start` is `Startup()`, the program's default main.
- **`FunctionReference`**: a function by name. The interpreter looks it up by its universal name, overloaded by
  arity. It is stored as a plain string.
- **`ProgramValue`**: one value type for arguments, `Bool | Integer | Number | NumberList`. The interpreter gets
  numbers (a Bool becomes 1/0), and the harness reports a failing invocation's values in the same type.
- **`ExecutionLimits`**: all bounds of a run, whatever engine runs it; each engine enforces those it can measure
  without slowing the run down. The interpreter counts steps, turtle commands, call depth, loop iterations and list
  operations, and measures no time. Pyodide counts the characters a run writes (`maxOutput`) and the turtle commands
  it records (`maxCommands`) and stops it after `maxSeconds`; a run that traces each line anyway (the debugger's, a
  unit test's) also counts executed lines (`maxSteps`), and the debugger's records at most `maxRecordedSteps` steps.
  A unit test runs on the shared worker, which no time limit may stop, so its lines bound it
  (`ExecutionLimits.unitTest`). A step is an executed line, when counted as when recorded.
- **`ProgramRunRequest(entry, limits, recordSteps)`**: what a run asks for, whichever engine runs it.
  `resolved(state)` names the main method the run starts at (`RunnableProgram.request`), so equal runs have equal
  requests and share one annotation record.
- **`ExecutionOutcome`**: how a run ended, `Completed | Unrunnable(reason) | Failed(message) | LimitExceeded |
  TimedOut(reason) | Cancelled`. `ProgramExecution` stays the interpreter's internal result.

## One record: `ProgramRunRecord`

Both engines record a run as one
[`ProgramRunRecord`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/ProgramExecutionRecord.scala),
in one of two variants by whether the request asked for steps:

- `Console(request, outcome, log, observations)`: the run's log. `observations` holds what only the interpreter
  observes (the program's executed calls, the data commands that sorting exercises replay).
- `Stepped(request, outcome, start, steps)`: the log before the first line (`start`) and each line with what running
  it logged ([`ProgramStep`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/python/ProgramStep.scala)).
  The state before a step derives from the steps before it (`logBefore`, `turtleCommandsBefore`).

Both share [`ProgramExecutionRecord`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/ProgramExecutionRecord.scala):
`request`, `entry`, `outcome`, `log`, the `failure` text to show, and `commands(module)`, the typed calls the run made
of a predefined module (`turtleCommands`, and `completedTurtleCommands` for a completed run).

The log ([`ProgramLog`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/ProgramLog.scala)) keeps
the latest `ProgramLog.maxEntries` events and counts the rest. Its entries are typed:

| Entry | What it records |
| --- | --- |
| `Module(command)` | a call of a predefined module as a `ModuleCommand`, e.g. `Turtle(Forward(100))`; console text derives from it |
| `Call(text)` | a call of the program's own functions, as Pyodide traces it (`square(100)`, `Box -> grow(3)`) |
| `Warning(text)` | a note on the run, e.g. which main it started at |
| `Step(step)` | a line of a stepped run |

Output and errors are `Module` entries of the system module (`PrintToOut`, `PrintToErr`).

## One preparation: `RunnableProgram`

[`RunnableProgram.of(state, entry)`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/RunnableProgram.scala)
is the only place that turns a state into runnable code and resolves the entry: a startup run names the main method
it runs (the requested one, else the first the program does not call itself). It gives:

- `expression`: the BeExpression the interpreter runs (`ProgramRun.of`, `ProgramAnalysis.expression`);
- `python`: the console's Python, as written plus the main's call, or printed from the BeExpression. It is refused for a
  `Call` and for unreadable Python;
- `testModule(shared)`: the module the unit-test harness runs, as written or printed with its functions at module
  level ([`UnitTestModule`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/UnitTestModule.scala));
- `startNotes`: the warning naming the main method when the program has several.

The console and the tests use separate layouts on purpose, so that a trace shows the program's own calls.

## Engines

- **Static**: `ProgramRun.of(state, request)` runs the interpreter within the request's limits. The startup run at the
  default main with default limits is the one in the program's analysis (`ProgramAnalysis.run`), which the annotator
  takes from `ExecutionContextInformation.analysis` (the client's shared `ProgramAnalyzer` cache) instead of running
  the program again.
- **Pyodide**: the worker command `worker.runProgram` (`RunProgramRequest(state, run)`) prepares the program with
  `RunnableProgram` and runs it on the isolated worker in one job (`WorkerCommands.runningProgram`).
  It runs the program's execution Python
  ([`ExecutionRecording`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/ExecutionRecording.scala),
  the pipeline step `ProgrammingStateConverter.executionModule` with the pattern `execution-recording`): each call of a
  predefined module goes to a recording stub, generated from `TurtleOperations`, which reports it to the runtime's
  `_eva_record`. A converted program's calls are written as calls of the stubs (`_eva_turtle.forward(100)`); Python
  as written keeps its text, as rewriting call sites cannot follow aliases (`from turtle import *`), and its prelude
  binds the stubs as the module `turtle` and as globals. The prelude runs apart, so the program keeps its line
  numbers. Only Python as written runs stepped, as other languages' lines are not the student's; another stepped
  request is `Unrunnable`.

## One Python runtime

Console, debugger and unit tests run the program through one Python module,
[`PythonRuntime`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/python/PythonRuntime.scala).
`PythonConsoleProgram.wrap` and the harness script only choose how it reports and what drives it. A `Run` gives the
fresh namespace a run starts in (its prelude binds the stubs, whose calls reach `_eva_record`: each counted, then
reported as the `ModuleCommand` the interpreter records for it), counts what the run writes, and logs each call of a
function the program defines. Without steps it traces only calls (`sys.setprofile`, nearly free), so a console run
counts no lines; a debugger's or unit test's run traces each line with one `sys.settrace` function, which counts the
line, records it as a step and tells the harness's watchers of the program's calls and returns (recursion checks,
the calls that drew). A report decides where entries go: streamed to the worker as they happen (console, debugger),
printed (`Logged`), or collected for a test's record. A run ends with its outcome as the job's value
(`PythonConsoleProgram.outcome`): `Completed`, `LimitExceeded` (a budget, the recorded steps, memory or the recursion
depth ran out; also when the program catches the stop) or `Failed` with Python's traceback.

## Requests

`AnnotationRequest.Run(ProgramRunRequest)` is the one run request, alongside `OfAnswer`, `RunTest` and
`SimulateFlow`. The format chooses the engine and the request says what to run. Eva's Run is `OfAnswer`, a main
method's green flag is `Run(ProgramRunRequest(Startup(Some(main))))`, and the debugger's request is
`Run(ProgramRunRequest(recordSteps = true))` (`SteppedRuns`). The user's setting names its format in core
(`ProgramRunner.format`). Both formats run requests of different entries side by side (`concurrentRequests`), Pyodide
at most `maxConcurrentRuns` at once.

## Failures

An outcome is the answer's result, and it completes the annotation in every engine. A program that cannot start
(`Unrunnable`), raises an error (`Failed`), runs out of time (`TimedOut`) or exceeds a limit (`LimitExceeded`) gives a
record with that outcome. Pyodide ends the run with `FeedbackRun.ended(part)`, and `FeedbackControl` completes the
annotation with the parts so far; a program error keeps the frames of the program's code only for Python as written. `ProgramTraceAnnotator.shown` shows a completed record with a failure as failed.
Only a failure of the execution itself, such as a missing worker, fails the annotation, and a forced request retries
it.

## Unit tests

A unit test is a driver, not an entry. Its `run_program()`, `run_program(main="Game.main")` and
`run_function(name, args)` make entries, and the harness reports the entry of a failed assertion as
`ProgrammingTestInvocation(entry: ProgramEntry, …)`. A main method is named as code calls it (`MainEntry.name`) and
resolved by `RunnableProgram` like any startup entry: the test module carries the program run from each main
(`TestModule.mains`), and a name the program lacks is `Unrunnable`. The request to
the harness is one typed `HarnessRequest` with the test's `ExecutionLimits` and the module's execution Python prelude
(the harness records the recording stubs' calls as a drawing's rows), passed as the context entry `_eva_request`; the
harness's report is read as a typed `HarnessReport` through `JsonText`. `ProgramTest.sharedProgram` chooses the
converted program even for Python.

A test's verdict ([`BeTestResult`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/unittest/BeTestResult.scala))
follows the failure rule: `Passed`, or `Failed(why)`, where `why` is a failed assertion or the program's own outcome.
A program that cannot be read or started is `Unrunnable`, one that raises is `Failed`, and one that exceeds the
harness's budget (an endless loop) is `LimitExceeded`: each is a fault of the answer, not of finding the result. Only
a run that reached no verdict (no Python, an invalid test definition, an invalid report) fails, so a forced grading
runs it again.

A failed test holds the record of the program run it called last (`ProgrammingTestRunner.Result.run`, a `Console`
`ProgramRunRecord` with that run's entry, outcome and log, without steps), so the recorded test run
(`ProgramTestRun`) can show what the program did. A run whose entry no `ProgramEntry` describes (arguments that are
not `ProgramValue`s) has no record. How a failed test shows its run is open.

A failed assert of one comparison (`assert add(1, 2) == 3`, any operator) also reports both values
([`AssertionComparison`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/unittest/AssertionComparison.scala),
`Result.comparison`): the harness splits such an assert so that each side is evaluated once and bound before the
comparison, since evaluating it again could call the learner's code twice and show other values. The expected side is
the literal one where only one side is a literal, else the right one. Only the feedback demo shows the values; showing
them in workbook exercises needs a technical and a UI design first.

## Rules

- A unit test wraps entries. There is no entry case for tests, because a test checks results and is not itself a start.
- `FunctionReference` holds only a name. An owner or a parameter count is added only when a caller needs one.
- Steps are a flag of the request, not a format: a console run never pays for them.
- Limits are part of the request; annotators have no limit parameters.
- A test's Python form (as written or converted) is an explicit choice on `ProgramTest`. Some tests rely on Python
  semantics that the BeExpression lacks.
- Run records are stored only in the current shape; records of earlier shapes are not read, as annotations are
  derived. The GdP reader (`GdpDeployedProgram`) reads deployed traces as `entry = Startup()` and
  `outcome = Completed`, with their turtle calls as `Call` text.
- Annotation formats share `AnnotationRequest`. There are no request types per format, because the annotation framework
  is shared with the evacuation simulation.

## Planned: one API, the engine as a flag of the request

Status: designed and decided, not implemented yet. Until it is, the sections above describe the code.

Goal: a flag chooses how a program runs; the API is otherwise identical. Not everything can run in Pyodide (the server
on the JVM need not have it), and the static interpreter cannot run anything dynamic (e.g. `fetch_text` reading a URL;
it has no case for `BeIntrinsic.FetchText`).

### Structure

- **The engine is part of the request.** `ProgramRunRequest(entry, limits, recordSteps, engine, observe, recordCalls,
  inputs)` with `enum ProgramEngine { Static, Pyodide, PyodideOrStatic }` in `vm/execution` (the setting
  `ProgramRunner` in `workbook/session/user` becomes this enum, as `vm` may not depend on `workbook`). There is one
  format, `ProgramRunFormat`, and one annotator that hands the request to the engine it names; `PyodideTraceFormat`
  and its second annotator go. Equal requests, engine included, share one run. The record names the engine that
  actually ran, as a `PyodideOrStatic` request can be answered by either.
- **One way to run, asynchronous only.** Every run is a request to an engine; there is no public synchronous run. The
  interpreter runs synchronously only inside the static engine (on the worker or in a `Future`, as `ProgramAnalysis.of`
  already does). `ProgrammingStateBeExpression.programExecution`, `execute`, `turtleCommandExecutionInfo`,
  `TurtleProgramAnalysis.apply` and all direct calls of `ProgramRun.of` go: `ProgrammingHintScaffolder` and
  `ProgramDataTestGrader.evaluate` read the run as an annotation, `TurtleGraphic.drawnBy` and `WrittenStatements` read
  the record.
- **Same types, gaps as `Unrunnable`.** Both engines take the same request and give the same `ProgramRunRecord`. What an
  engine cannot do ends the run as `Unrunnable(reason)`: steps statically, `fetch_text` statically, observations in
  Pyodide. `Call` entries run in Pyodide too (the console Python without the startup call, the function called with
  its `ProgramValue`s as literals). Observations collected by tracing in Python and static steps are later work, each
  with its own design.
- **The call site is in the log.** `ProgramLogEntry.Module` carries the place in the learner's code of the call that
  issued the command: statically from `sourceOrigins` (a text) or the block number (Snap, `SnapBlockMarks`), in Pyodide
  from the caller's line (`sys._getframe(1).f_lineno` in the recording stub), only for Python as written. "Find the
  line" reads it from the record instead of `ProgramExecution.turtleCalls`. Measured on the JVM: the static run of the
  counting exploration (40 lines) takes 2.5–8 ms, today's `WrittenStatements.of` 0.4–1.1 ms, and the record is cached
  per language instead of computed on each switch and grading; the line lookup costs 0.1–0.15 µs per call in CPython.
- **Target drawings are runs of the sample solution.** A recreate-shape exercise holds its sample solution instead of a
  stored target drawing; graders and previews request its run (asynchronous, shared), with the same flag as any run.
  `ShapeOfTheDay`, `CreateEmbroideryWorkbook` and `EmbroideryExplorations.drawing` no longer run programs when the
  workbook is built.
- **Graders that need observations ask for them.** `observe`, like `recordSteps`: data and usage graders
  (`ProgramDataTestGrader`, `CommandUsageGrader`) set it, Pyodide answers it as `Unrunnable`, so empty observations are
  never graded.
- **Runs are not saved.** Run annotations stay in the session's `FeedbackControl`, where equal requests share them
  (`AnnotationFormat.persisted = false`); they are no longer written to IndexedDB or the server's `annotation_event`.
  Every reader is in the client (console, debugger, previews, graders through `GradingEvidence`); no server code reads
  a `ProgramRunRecord`, and gradings save their own result. After a reload the console is empty until the program
  runs again.
- **No truncation, only stops.** `ProgramLog.maxEntries`, `omitted`, the console's "…" and `log.complete` go: a run is
  never shortened, only ended by a limit. Output is bounded by `maxOutput`, module commands by `maxCommands`, steps by
  `maxRecordedSteps`. The trace of the program's own calls (`Call` entries, shown only in the console) is written only
  when the request asks (`recordCalls`, the console's runs); such a run stops after `maxCalls` (100,000) calls as
  `LimitExceeded`. Graders and previews write no trace and have no call limit, so a recursive `fib(25)` runs there.
- **Inputs of modules are part of the request.** `inputs: ModuleInputs` holds values per module, e.g. a sequence of
  values per Arduino pin for `analogRead`/`digitalRead`: each call gives the next value, then the last one stays; a pin
  without values reads 0, in both engines. The interpreter reads them at the intrinsic, Pyodide passes them to the
  recording stubs' prelude (designed with Arduino C, in progress).

### Behavior

- **Who chooses the engine.** The user's setting is the preference for the learner's own runs (Run, green flags).
  Graders have their own preference, by default `PyodideOrStatic`. The debugger asks for Pyodide.
- **Fallback.** `PyodideOrStatic` runs statically when Pyodide is not available (no worker: server, JVM) or cannot run
  the request (`Unrunnable` for a missing capability, e.g. a `Call` with observations or a call site in Java); a
  program's error or exceeded limit stays the result. `Pyodide` never falls back: without a worker the run fails as a
  failure of the execution, and a forced request retries it.
- **A gap in the console.** A run an engine cannot do shows its reason like any `Unrunnable`; the engine is switched
  in the settings.

Out of scope: unit tests. Their driver is the Python harness (`ProgrammingTestRunner`); there is no static one.

## Open

- **Static steps**: the interpreter could record steps for Java and Snap debuggers.
- **Observations in Python**: the shared Python runtime could collect `RunObservations` by tracing, so that `observe`
  no longer needs the static engine.
- **A failed test's run**: how grading feedback shows the run a failed test holds (its UX, and whether hidden tests
  show it).
- **Is the static interpreter needed?** Per operation it is far slower than Python (a loop of 100,000 iterations:
  about 1 s on the JVM, about 12 ms in CPython; Pyodide is a few times slower than CPython but has to load first). It
  is kept for what Pyodide cannot give: an instant result without a worker (Run, the analysis, turtle previews), runs
  on the server, in JVM tests and when workbooks are generated, every language on its BeExpression, and the
  observations data and usage graders and hints rely on (`RunObservations`: argument lists, list operations, return
  value, call counts). The shared Python runtime could collect those observations by tracing; whether the interpreter
  then stays only for the server, generated workbooks and the instant start needs its own design.
