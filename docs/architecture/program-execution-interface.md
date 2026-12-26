# One interface for program executions

The workbook runs a student's program in three ways: the static interpreter ([`ProgramRun`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/ProgramRun.scala)),
Pyodide (Run, trace and debugger, [`ProgramTraceAnnotator`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/ProgramTraceAnnotator.scala))
and the unit-test harness ([`ProgrammingTestRunner`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/unittest/ProgrammingTestRunner.scala)).
They share one vocabulary for where a run starts, with which values and limits, and how it ended, and one place that
prepares a program for a run. The engines themselves are separate.

## Types (`it.evadid.vm.execution`)

- **`ProgramEntry`**: where a run starts. `Startup(main: Option[StructurePath])` runs the program from its start, at
  main method `main` (by default the first that the program does not call itself). `Call(function: FunctionReference,
  arguments: Seq[ProgramValue])` calls a function after the startup code. `ProgramEntry.start` is `Startup()`.
- **`FunctionReference`**: a function by name. The interpreter looks it up by its universal name, overloaded by
  arity. It is stored as a plain string.
- **`ProgramValue`**: one value type for arguments, `Bool | Integer | Number | NumberList`. The interpreter gets
  numbers (a Bool becomes 1/0), and the harness reports a failing invocation's values in the same type.
- **`ExecutionLimits`**: the interpreter's counts (steps, commands, call depth, …).
- **`ProgramRunRequest(entry, limits)`**: what a run asks for, whichever engine runs it. `normalized(state)` drops a
  main that is the program's first, so equal runs share one annotation record.
- **`ExecutionOutcome`**: how a run ended, `Completed | Unrunnable(reason) | Failed(message) | LimitExceeded |
  TimedOut(reason) | Cancelled`. `ProgramExecution` stays the interpreter's internal result.
- **`ProgramExecutionRecord`**: what `ProgramRun`, `ProgramTrace` and `ProgramSteps` share: `entry`, `outcome`, `log`,
  `completed` and the `failure` text to show.

## One preparation: `RunnableProgram`

[`RunnableProgram.of(state, entry)`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/RunnableProgram.scala)
is the only place that turns a state into runnable code. It picks the main method and gives:

- `expression`: the BeExpression the interpreter runs (`ProgramRun.of`, `ProgramAnalysis.expression`);
- `python`: the console's Python, as written plus the main's call, or printed from the BeExpression. It is refused for a
  `Call` and for unreadable Python;
- `testModule(shared)`: the module the unit-test harness imports, as written or printed with its functions at module
  level ([`UnitTestModule`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/UnitTestModule.scala)).

The console and the tests use separate layouts on purpose, so that a trace shows the program's own calls.

## Requests

`AnnotationRequest.Run(ProgramRunRequest)` is the one run request, alongside `OfAnswer`, `RunTest` and
`SimulateFlow`. The format chooses the engine (`ProgramRunFormat`, `PyodideTraceFormat`, `ProgramStepsFormat`), and
the request says what to run. Eva's Run is `OfAnswer`, and a main method's green flag is
`Run(ProgramRunRequest(Startup(Some(main))))`. A format refuses requests that it cannot run: the static format through
`runOf`, Pyodide through `ProgramTraceAnnotator.entryOf`.

## Failures

An outcome is the answer's result, and it completes the annotation in every engine. A program that cannot start
(`Unrunnable`), raises an error (`Failed`), runs out of time (`TimedOut`) or exceeds a limit gives a record with that
outcome. Pyodide ends the run with `AnnotationRun.ended(part)`, and `FeedbackControl` completes the annotation with the
parts so far. `ProgramTraceAnnotator.shown` shows a completed record with a failure as failed. Only a failure of the
execution itself, such as a missing worker or an invalid harness report, fails the annotation, and a forced request
retries it.

## Unit tests

A unit test is a driver, not an entry. Its `run_program()` and `run_function(name, args)` make entries, and the
harness reports the entry of a failed assertion as `ProgrammingTestInvocation(entry: ProgramEntry, …)`. The request to
the harness is one typed `HarnessRequest`, passed as the context entry `_eva_request`. `ProgramTest.sharedProgram`
chooses the converted program even for Python.

## Rules

- A unit test wraps entries. There is no entry case for tests, because a test checks results and is not itself a start.
- `FunctionReference` holds only a name. An owner or a parameter count is added only when a caller needs one.
- A Pyodide time-out is `TimedOut`, the answer's result, so an endless loop does not rerun on every Run.
- A test's Python form (as written or converted) is an explicit choice on `ProgramTest`. Some tests rely on Python
  semantics that the BeExpression lacks.
- Run records and data graders are stored only in the current shape. The GdP reader (`GdpDeployedProgram`) reads
  deployed traces as `entry = Startup()` and `outcome = Completed`.
- Annotation formats share `AnnotationRequest`. There are no request types per format, because the annotation framework
  is shared with the evacuation simulation.

## Open

- **Calls in Pyodide**: a `Call` is unrunnable in the console and the debugger, because nothing asks for one yet.
- **Main method for unit tests**: tests run from the default main, because nothing asks to choose another.
- **Limits**: the Pyodide time limit stays the annotator's `timeout`, and the harness budget stays in its script.
- **Harness report**: only the request is typed. The report is checked by hand in `ProgrammingTestRunner.decode`.
