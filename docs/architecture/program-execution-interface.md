# One interface for program executions

The workbook runs a student's program with two engines: the static interpreter on the program's BeExpression (the
"simulator") and Pyodide on an isolated worker
([`ProgramTraceAnnotator.runInPyodide`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/ProgramTraceAnnotator.scala)).
One annotator,
[`ProgramRunAnnotator`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/ProgramRunAnnotator.scala),
hands each request to the engine it names.
Unit tests drive the program through a Python harness
([`ProgrammingTestRunner`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/unittest/ProgrammingTestRunner.scala)).
Every run differs from another only along three axes:

| Axis | Values | Chosen by |
| --- | --- | --- |
| **Engine** | static, Pyodide, Pyodide or else static | the request (`ProgramRunRequest.engine`, `ProgramEngine`) |
| **Recording** | the log, also each line with the program's calls and variables, or also the variables at the end | the request (`ProgramRunRequest.recording`, `ProgramRecording`) |
| **Driver** | the program's own entry, or a unit test calling entries | the request (`AnnotationRequest.Run` or `RunTest`) |

Every run also records what it called, as a `ProgramEntry`.

## Types (`it.evadid.vm.execution`)

- **`ProgramEntry`**: where a run starts. `Startup(main: Option[StructurePath])` runs the program from its start, at
  main method `main`. `Call(function: FunctionReference, arguments: Seq[ProgramValue])` calls a function after the
  program's definitions; the startup code does not run. `ProgramEntry.start` is `Startup()`, the program's default main.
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
- **`ProgramRunRequest(entry, limits, recording, recordCalls, engine, observe, …)`**: what a run asks for, the engine
  included. `recording` is `Log` (a console run), `Steps` (the debugger's) or `End` (the live mode's: the variables the
  run ends with, as one last step). `randomSeed` makes random numbers the same in every run of an engine; the interpreter draws the
  same ones also without it (`RandomNumbers`), so that previews keep still, but not the ones Python draws from that seed. `resolved(state)` names the main method the run starts at (`RunnableProgram.request`), so equal runs have
  equal requests and share one annotation record. `observe` asks for `RunObservations`, which only the interpreter
  collects.
- **`ProgramEngine`**: `Static`, `Pyodide`, or `PyodideOrStatic` (Pyodide where it can run the request, else static,
  [fallback](#engines)). It lives in `vm/execution`, as the user's setting (`FractionalCodeEditorConfig.runner`) and
  the request both use it.
- **`ProgramFile(name, text, module)`**: a file a run executes, under its own name (`Circle.py`), importable as
  `module` (`Circle`); a converted program is the one file `PythonRuntime.programFile` (`<workbook>`).
  **`ProgramLine(file, line)`** is a place in them: of a step, a call in a step's frames and a module call's site.
- **`ExecutionOutcome`**: how a run ended, `Completed | Unrunnable(reason) | Failed(message) | LimitExceeded |
  TimedOut(reason) | Cancelled`, the reasons texts core names (`MessageText`, entries `Message-Run…`). Outcomes are
  never stored: runs live in the session (`ProgramRunFormat.persisted = false`) and a unit-test result keeps only its
  error's words. `ProgramExecution` stays the interpreter's internal result.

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
`request`, `entry`, `outcome`, `log`, `ranOn` (the engine that ran it, as a `PyodideOrStatic` request can be answered by
either), the `failure` text to show, and `commands(module)`, the typed calls the run made
of a predefined module (`turtleCommands`, and `completedTurtleCommands` for a completed run).

The log ([`ProgramLog`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/ProgramLog.scala)) keeps
every event; it is never shortened, as the run's limits stop the run instead (`maxOutput`, `maxCommands`, and
`maxCalls` for a run that traces the program's calls). Its entries are typed:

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
- `python`: the console's files. A program of Python modules only runs as written
  (`RunnableProgram.runsAsWritten`), each module a file in the run order of `mergeModules`
  (`ProgrammingStateConverter.runOrder`: modules that only define first, the others in program order) and the main's
  call after the last; any other program is the one file its BeExpression prints. It is refused for
  unreadable Python;
- `pythonCall`: for a `Call`, the function by the name that Python calls it (`Zeichnung.koch`, an overload's `koch_2`)
  and its values;
- `testModule(shared)`: the files the unit-test harness runs, as written as the console's or printed with its
  functions at module level ([`UnitTestModule`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/UnitTestModule.scala));
- for a `Call`, `expression` and `python` hold only the program's definitions
  ([`CallDefinitions`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/CallDefinitions.scala)), as
  `DefinitionOrder` tells them from the startup's script statements: imports, functions, classes and module variables
  whose value calls nothing (in a converted program: declared variables with their value, and a first assigned literal,
  as `ModuleLayout` places them). These definitions do run before the call, so a declared variable's value
  (`static int k = read()`) and a class body still draw, print or wait for input; script statements do not. A variable
  only script statements compute is missing, and so is what is defined by it. In Python as written each statement left
  out becomes `pass`, so that lines keep their numbers. A definition the interpreter cannot compute fails there only
  where it is used. A call starts at a function of the module or a static method (`FunctionReference.definitionIn`);
- `startNotes`: the warning naming the main method when the program has several.

The console and the tests use separate layouts on purpose, so that a trace shows the program's own calls.

## Engines

- **Static**: `ProgramRun.of(state, request)` runs the interpreter within the request's limits. The startup run at the
  default main with default limits is the one in the program's analysis (`ProgramAnalysis.run`), which the annotator
  takes from `ExecutionContextInformation.analysis` (the client's shared `ProgramAnalyzer` cache) instead of running
  the program again.
- **Pyodide**: the worker command `worker.runProgram` (`RunProgramRequest(state, run)`) prepares the program with
  `RunnableProgram` and runs it in one job (`WorkerCommands.runningProgram`) on the worker its `ProgramStop` names:
  `Manual` (the learner's runs, the debugger) on a worker of its own (`isolatedExecution`), which Stop and the run's
  `maxSeconds` terminate; `Limits` (`ProgramRunRequest.graded`: graders' and sample solutions' runs) on the page's
  shared execution worker, which keeps Pyodide loaded and is replaced when a run exceeds `ExecutionLimits.shared`'s
  time, so a run there needs no new worker and no Pyodide start.
  It runs the program's execution Python
  ([`ExecutionRecording`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/ExecutionRecording.scala),
  the pipeline step `ProgrammingStateConverter.executionModule` with the pattern `execution-recording`): the modules
  `turtle`, `arduino` and `robot` a program imports are recording stubs, generated from `TurtleOperations`, `ArduinoFunctionality.operations` and
  `RobotFunctionality.operations`, which report each call to the runtime's `_eva_record`. Any other library a program uses and takes along
  (`web`, `workbook_helper`) is its file. The prelude makes these modules, and the run puts back what stood in their
  place when it ends. An
  Arduino read answers its pin's next value from the run's `ModuleInputs` (`_eva_inputs`), as the interpreter does, and
  `millis` the delays so far. A robot call applies the world's rules through the JavaScript module `_eva_robot` the
  worker registers (`RobotBridge`), starting from the run's world ([robot workbook](workbooks/robot.md)).
  The turtle's queries (`xcor`, `ycor`) answer from the position the stubs keep, moved by each call as
  `TurtlePathBuilder` moves the interpreter's turtle. Every program keeps its text, Python as written and the
  module a converted program is: it reaches a library by its own import, in whatever form (`from turtle import *`). The
  prelude runs apart, so the program keeps its line numbers.
- **What Pyodide cannot run** is decided in one place, `ProgramTraceAnnotator.unsupported`: steps of anything but
  Python as written (other languages' lines are not the student's), observations (`observe`) and a
  program missing a module input (`ModuleInputs.missing`: a robot program without a world, which the static run asks
  as well). Such a request ends as `Unrunnable(reason)` without starting a worker.
- **Fallback.** `PyodideOrStatic` runs statically when Pyodide cannot run the request or no worker is available (the
  server, the JVM); a program's error or exceeded limit stays the result. `Pyodide` never falls back: without a worker
  the run fails as a failure of the execution, and a forced request retries it.

## One Python runtime

Console, debugger and unit tests run the program through one Python module,
[`PythonRuntime`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/python/PythonRuntime.scala).
`PythonConsoleProgram.wrap` and the harness script only choose how it reports and what drives it. A `Run` gives the
fresh namespace a run starts in (its prelude binds the stubs, whose calls reach `_eva_record`: each counted, then
reported as the `ModuleCommand` the interpreter records for it), runs the files one after another in that namespace,
each compiled under its own name, so tracebacks, steps and sites name the file, then the call of a run that starts at one (its values passed as kind and text, `PythonRuntime.argumentList`, as the harness passes them), counts what the run writes, and, when the request asks
(`recordCalls`: the console's runs and the debugger's), logs each call of a function the program defines, counted
against `maxCalls`; a unit test's run logs none. Without steps it traces only those calls (`sys.setprofile`, nearly
free), so a console run counts no lines; a debugger's or unit test's run traces each line with one `sys.settrace` function, which counts the
line, records it as a step and tells the harness's watchers of the program's calls and returns (recursion checks,
the calls that drew). A report decides where entries go: streamed to the worker as they happen (console, debugger),
or collected for a test's record. A run ends with its outcome as the job's value
(`PythonConsoleProgram.outcome`): `Completed`, `LimitExceeded` (a budget, the recorded steps, memory or the recursion
depth ran out; also when the program catches the stop) or `Failed` with Python's traceback.

Files share the one namespace, as the merged module did: a file sees what the files before it defined. An import of
an own file (`from Circle import Circle`, `import Circle`) finds it in `sys.modules` as a view of that namespace
(`Imported`), so it neither runs the file again nor needs a file system; the run puts back what `sys.modules` held
before.

## Requests

`AnnotationRequest.Run(ProgramRunRequest)` is the one run request of the one format, `ProgramRunFormat`, alongside
`OfAnswer`, `RunTest` and `SimulateFlow`. The request says what to run and by which engine; equal requests, engine
included, share one run. The learner's own runs use the engine the user prefers
(`ExecutionContextInformation.preferredEngine`, from the setting) and read the exercise's inputs
(`ProgrammingExercise.inputs`: input lines, pins, a robot's start world): `OfAnswer`, the run after a change, becomes
the whole program traced for the console; Eva's Run, green flags, debugger and live
mode complete their requests with both (`ProgramRunAnnotator.learnerRun`), and the previews of the answer's own run
(`ContentView.Steps`, `StaticTurtleDrawing`) analyse it with the same inputs (`ProgramAnalysisRequest`). A robot task's
line reads them too but runs as tests do (`ProgramRunRequest.graded`), so it shows the world its test judges. Tests, and the
previews showing what a test judges, name inputs of their own. The debugger asks for
`Run(ProgramRunRequest(recording = Steps, recordCalls = true, engine = Pyodide))` (`SteppedRuns`), the live mode runs
`LiveProgram.request` ([live mode](program-analysis-and-execution.md#live-mode)). Graders judging
what a run draws or calls ask for `ProgramRunRequest.graded` (`PyodideOrStatic`, `ProgramStop.Limits`, on the shared
worker); those that read observations (`CommandUsageGrader`, `ProgramDataTestGrader`) ask with `observe`, which
Pyodide refuses, so they run statically. Requests run side by side (`concurrentRequests`); at most
`maxConcurrentRuns` that may use a worker of their own (`WorkbookInteractionAnnotator.limited`: any engine but
`Static`, not bounded by its limits) run at once; runs on the shared worker wait there in turn.

## One run service

Every run is a request to an engine; there is no public synchronous run. The interpreter runs synchronously only inside
the static engine (`ProgramRun.of`, on the worker or in a `Future`, as `ProgramAnalysis.of` does); JVM specs call it
through the test fixture `StaticRuns`. A learner's answer runs as an annotation (`ProgramRunFormat`), which graders
read from their evidence (`ProgramRunAnnotator.read`). A program that is no answer (a sample solution, the program of a
find-the-line exercise) runs through `ExecutionContextInformation.run(state, request)`: by default
`ProgramRunAnnotator.result`, the same dispatch as the annotator with its parts joined; the page caches it per state
and request (`FullInfo`, an `EvaDataCache` of 64 runs), so a preview, a grader and a hint share one run.

- **Runs are not saved.** Run annotations stay in the session's `FeedbackControl`, where equal requests share them
  (`AnnotationFormat.persisted = false`); the history, IndexedDB and the server's `annotation_event` hold none. Every
  reader is in the client (console, debugger, previews, graders through `GradingEvidence`), and gradings save their own
  result. After a reload the console is empty until the program runs again.
- **Target drawings are runs of the sample solution.** A recreate-shape exercise's `ShapeTarget` is a written drawing
  or a sample solution, whose drawing graders, hints and previews request with `ProgramRunRequest.graded`
  ([programming exercises](programming-exercises.md)). Workbooks run no program when they are built.
- **The call site is in the log.** `ProgramLogEntry.Module` carries the place in the learner's code of the call that
  issued the command (`site`, a `ProgramLine`): statically the module and text line from `sourceOrigins` or the block
  number (Snap, `SnapBlockMarks`, in the file `ProgramLine.snapProject`), in Pyodide the file and line of the
  program's frame (`Runtime.site()`), only for Python as written
  (`RunnableProgram.sites`; `ProgramTraceAnnotator` drops them otherwise). "Find the line" reads it from the record of
  a `Static` run ([find the line](find-line-exercise.md)): the static run of a 40-line exploration takes a few
  milliseconds and is cached per language.

## Failures

An outcome is the answer's result, and it completes the annotation in every engine. A program that cannot start
(`Unrunnable`), raises an error (`Failed`), runs out of time (`TimedOut`) or exceeds a limit (`LimitExceeded`) gives a
record with that outcome. Pyodide ends the run with `FeedbackRun.ended(part)`, and `FeedbackControl` completes the
annotation with the parts so far; a program error keeps the frames of the program's files
(`RunnableProgram.writtenFiles`) only for Python as written. `ProgramTraceAnnotator.shown` shows a completed record with a failure as failed.
Only a failure of the execution itself, such as a missing worker, fails the annotation, and a forced request retries
it.

## Unit tests

A unit test is a driver, not an entry. Its `run_program()`, `run_program(main="Game.main")` and
`run_function(name, args)` make entries; `run_program()` starts at the test's own entry (`ProgramTest.entry`, from
`ProgrammingTestGrader.entry`): the program's start, a main method, or a call, which needs the shared program; `pins={"A0": [300, 700]}` on either gives the run the Arduino library's inputs
(`ModuleInputs`, a single number standing for a sequence of one). Each run's result holds `"output"`, what that run wrote
to standard output (a call's, like its commands, without the module's initialization), so a test checks printed text as `run_program()["output"] == "…"`
(`ProgrammingUnitTestGrader.printing`). The harness reports the entry of a failed assertion as
`ProgrammingTestInvocation(entry: ProgramEntry, …)`. A main method is named as code calls it (`MainEntry.name`) and
resolved by `RunnableProgram` like any startup entry: the test module carries the program run from each main
(`TestModule.mains`), and a name the program lacks is `Unrunnable`. The request to
the harness is one typed `HarnessRequest` with the test's `ExecutionLimits` and the module's execution Python prelude
(the harness records the recording stubs' calls as rows: a turtle command's as a drawing's row, an Arduino call as its
operation and arguments, `["digitalWrite", 8, 1]`, in the same `"commands"`), passed as the context entry `_eva_request`; the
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

## Open

- **`import Circle` in a shared namespace**: a module import binds the name `Circle` to the module's view, so a class
  `Circle` that an earlier file defined is now reached as `Circle.Circle` in every file. The merged module had the same
  namespace; separate namespaces per file would follow Python exactly but change what a program of several files sees.

- **Static steps**: the interpreter could record steps for Java and Snap debuggers.
- **Observations in Python**: the shared Python runtime could collect `RunObservations` by tracing, so that `observe`
  no longer needs the static engine.
- **A failed test's run**: how grading feedback shows the run a failed test holds (its UX, and whether hidden tests
  show it).
- **Is the static interpreter needed?** Per operation it is far slower than Python (a loop of 100,000 iterations:
  about 1 s on the JVM, about 12 ms in CPython; Pyodide is a few times slower than CPython but has to load first). It
  is kept for what Pyodide cannot give: an instant result without a worker (Run, the analysis, turtle previews), runs
  on the server and in JVM tests, every language on its BeExpression, and the
  observations data and usage graders and hints rely on (`RunObservations`: argument lists, list operations, return
  value, call counts). The shared Python runtime could collect those observations by tracing; whether the interpreter
  then stays only for the server and the instant start needs its own design.
- **Inputs as an editor tab**: the learner's own runs read the exercise's inputs, which only the author sets. A tab
  "Inputs" in Eva, where learners change them for their runs, is planned; the console does not ask for input.
