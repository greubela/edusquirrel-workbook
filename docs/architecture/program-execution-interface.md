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
- **`ExecutionLimits`**: all bounds of a run, whatever engine runs it; each engine enforces those it can measure. The
  interpreter counts steps, turtle commands, call depth, loop iterations and list operations; Pyodide stops a run after
  `maxSeconds` and a stepped run after `maxRecordedSteps` steps; the unit-test harness counts executed lines and
  opcodes (`maxSteps`), characters written (`maxOutput`) and turtle commands (`ExecutionLimits.unitTest`).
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
- `testModule(shared)`: the module the unit-test harness imports, as written or printed with its functions at module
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
  numbers. `PythonConsoleProgram.wrap` defines `_eva_record` (each call recorded as the `ModuleCommand` the interpreter
  records for it), traces the program's own calls and, for a stepped run, adds `sys.settrace`.
  Only Python as written runs stepped, as other languages' lines are not the student's; another stepped request is
  `Unrunnable`.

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
record with that outcome. Pyodide ends the run with `AnnotationRun.ended(part)`, and `FeedbackControl` completes the
annotation with the parts so far. `ProgramTraceAnnotator.shown` shows a completed record with a failure as failed.
Only a failure of the execution itself, such as a missing worker, fails the annotation, and a forced request retries
it.

## Unit tests

A unit test is a driver, not an entry. Its `run_program()`, `run_program(main="Game.main")` and
`run_function(name, args)` make entries, and the harness reports the entry of a failed assertion as
`ProgrammingTestInvocation(entry: ProgramEntry, …)`. A main method is named as code calls it (`MainEntry.name`) and
resolved by `RunnableProgram` like any startup entry: the test module carries the program run from each main
(`TestModule.mains`), and a name the program lacks is `Unrunnable`. The request to
the harness is one typed `HarnessRequest` with the test's `ExecutionLimits` and the module's execution Python prelude
(the harness records the recording stubs' calls as a drawing's rows), passed as the context entry `_eva_request`; the harness's report is read as a typed `HarnessReport` through `JsonText`. `ProgramTest.sharedProgram`
chooses the converted program even for Python.

A test's verdict ([`BeTestResult`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/unittest/BeTestResult.scala))
follows the failure rule: `Passed`, or `Failed(why)`, where `why` is a failed assertion or the program's own outcome.
A program that cannot be read or started is `Unrunnable`, one that raises is `Failed`, and one that exceeds the
harness's budget (an endless loop) is `LimitExceeded`: each is a fault of the answer, not of finding the result. Only
a run that reached no verdict (no Python, an invalid test definition, an invalid report) fails, so a forced grading
runs it again.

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

- **Calls in Pyodide** (possible extension): a `Call` is unrunnable in the console and the debugger, because nothing
  asks for one yet. A `Call` run would write the console Python without the startup call, call the function with the
  arguments as Python literals of their `ProgramValue`s and return the result; with `recordSteps` the debugger could
  step through it. Uses: a data grader that needs Python semantics, or the debugger showing the call a grader failed
  on (would need its own UX design).
- **Static steps**: the interpreter could record steps for Java and Snap debuggers.
- The remaining steps of the [unified program execution](../project/program-execution/unified-program-execution.md)
  design: one Python runtime for console and tests.
