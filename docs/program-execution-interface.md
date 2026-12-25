# One interface for program executions (design, open)

Status: proposal, not yet agreed with Andre (project thread "Einheitliches Interface für Programmausführungen
entwerfen"). Nothing of it is implemented; the decisions below are open until recorded as agreed.

The workbook runs a student's program in three ways, which grew separately and describe the same things (where the
run starts, which function with which values, within which limits, how it ended) with different types. This design
gives all of them one vocabulary for the request, the start and the result, and one place that prepares a program for
a run. It changes no behaviour a student sees.

## Today

| | Static run | Pyodide run (Run, trace, debugger) | Unit-test grader |
| --- | --- | --- | --- |
| Request | `AnnotationRequest.RunProgram(ProgramRunConfig)`, `OfAnswer`, `RunMain` | `AnnotationRequest.OfAnswer`, `RunMain(main)` | `AnnotationRequest.RunTest(ProgramTest)` |
| Start | `ProgramEntry` = `Startup` \| `Call(function: String, arguments: Seq[ProgramArgument])`, plus `main: Option[StructurePath]` beside it (ignored for a call) | only a main method, `Option[StructurePath]` ([`ProgramTraceAnnotator.mainToRun`](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/ProgramTraceAnnotator.scala)) | a string in the Python test code: `run_program()` / `run_function("name", [args])`; the main method cannot be chosen |
| Function name | universal name, overload by arity ([`BeProgramInterpreter.callEntry`](../modules/core/shared/src/main/scala/it/evadid/vm/execution/BeProgramInterpreter.scala)) | – | the translated Python name of the shared module |
| Argument values | `ProgramArgument` = `Number` \| `NumberList` | – | Python literals; reported back as `ProgrammingTestInvocation.Scalar` = `Bool` \| `Integer` \| `Float64` |
| Program prepared by | `ProgramAnalysis.expression(state, main)` | `ProgramAnalysis.python` via `worker.programAnalysis`, `MainEntry.calledAfter` | [`ProgramForUnitTestExecution`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/unittest/ProgramForUnitTestExecution.scala) (own module layout and startup function; `sharedProgram` flag) |
| Limits | `TurtleExecutionLimits` (steps, commands, depth, …) | `timeout: FiniteDuration`, `maxSteps` for stepping | constants in the test script (`budget = [250000, 4096, 10000]`), source ≤ 32768, tests ≤ 8192 chars |
| Result | [`ProgramRun`](../modules/core/shared/src/main/scala/it/evadid/vm/execution/ProgramRun.scala) | `ProgramTrace` / `ProgramSteps` (`Seq[ProgramLogEvent]` + `main`) | `ProgrammingTestRunner.Result` |
| How a failure is told | `unrunnable: Option[String]` or `TurtleExecutionStatus.Failed`; the annotation completes | a failed `Future` → `AnnotationStatus.Failed`, retried on the next Run | `BeTestResult.Error(String)` → failed `Future` |
| Drawing | `recorded: List[ModuleCommand]` | traced calls in the log | `drawing: Option[List[TurtleCommand[Double]]]` |
| Worker payload | – | `RunPythonRequest(code, steps, turtleCalls)` | `RunPythonRequest(script, context = Map("_eva_source" → …, "_eva_observe_program" → …, …))`: untyped JSON in, untyped `value` out, checked by hand in `ProgrammingTestRunner.decode` |

Besides the three, static startup runs also happen in `ProgrammingStateBeExpression.programExecution` (read by
`ProgramAnalysis.turtle`, find-line and content generation) and `TurtleProgramAnalysis.apply`, and
`ProgrammingHintScaffolder` calls `ProgramRun.of` directly.

What this costs:

- **Three names for a start.** A main method is a `StructurePath`, a function a string in two different namespaces,
  and a test's start is hidden in Python text. A grader cannot ask "call `sort` with `[3, 1, 2]`" in Pyodide, a unit
  test cannot start at a chosen main method, and the debugger cannot step a call.
- **Two value types** for the same arguments (`ProgramArgument`, `ProgrammingTestInvocation.Scalar`).
- **Three preparations** of runnable code from a state, which can disagree on what a program is (e.g. which functions
  exist after conversion). This breaks the rule "one rule in exactly one place".
- **Five ways to say "it did not finish"**, and the distinction that matters — is this the answer's result, or did the
  execution itself fail and should be retried? — is decided differently per path: a static program error completes
  the annotation, the same error in Pyodide fails it and reruns on every Run.
- **Requests that do not fit their format** are refused only at run time (`mainToRun` answers `Left` for `RunTest`;
  `ProgramRunFormat.runOf` does not even match `SimulateFlow`).
- **Untyped worker contracts:** the unit-test harness passes eleven loose `_eva_*` keys and reads a hand-validated
  JSON object back.

## Design

Five types in `it.evadid.vm.execution` (core, no DOM), used by every way of running a program. Engines (static
interpreter, Pyodide, Pyodide stepped, unit-test harness) stay as they are; only what goes in and comes out is shared.

### 1. `ProgramEntry`: where a run starts

```scala
enum ProgramEntry derives ReadWriter {
  /** The program from its start: at main method `main`, by default its first ([[ProgramAnalysis.startMain]]). */
  case Startup(main: Option[StructurePath] = None)
  /** A call of the program's function `function` with `arguments`; the program's startup code runs before it. */
  case Call(function: FunctionReference, arguments: Seq[ProgramValue] = Nil)
}
```

- The main method moves *into* `Startup`, so `ProgramRunConfig.main` and its "ignored for a call" rule disappear, and
  `normalized` reduces to `Startup(main)` → `Startup(None)` when `main` is the program's first.
- `FunctionReference` names a function as the program defines it (owner and name, parameter count for overloads),
  resolved once per engine: to the interpreter's definition, and to the Python name of the prepared module
  ([`RunnableProgram`](#3-runnableprogram-the-one-preparation)). Authors still write `"sort"`
  (`FunctionReference.named("sort")`). See D2.
- A unit test is **not** an entry: its code is a driver that may make several entries. Its `run_program()` and
  `run_function(name, args)` *are* entries — the harness reads them as `ProgramEntry` and reports the one a failed
  assertion made as a `ProgramEntry` (replacing `ProgrammingTestInvocation.target/arguments`).

### 2. `ProgramValue`: one value type for arguments

```scala
enum ProgramValue derives ReadWriter {
  case Bool(value: Boolean)
  case Integer(value: BigInt)
  case Number(value: Double)
  case NumberList(values: Seq[Double])   // a new list per run, which the call may change
}
```

Replaces `ProgramArgument` and `ProgrammingTestInvocation.Scalar`. The interpreter supports what it supports today
(numbers, number lists) and refuses the rest with a reason (better unsupported than weird); the Python harness supports
all. The validation of reported values (size, bit length, finite doubles) stays in one place, the value's codec.

### 3. `RunnableProgram`: the one preparation

```scala
object RunnableProgram {
  /** `state` (a pseudo answer's conversion) prepared to run from `entry`, or why it cannot run. */
  def of(state: ProgrammingState, entry: ProgramEntry): Either[String, RunnableProgram]
}
final case class RunnableProgram(entry: ProgramEntry, expression: ProgrammingStateBeExpression,
    python: Either[String, PythonProgram])

/** Python that runs, as written or printed from the BeExpression, with the names its functions have there. */
final case class PythonProgram(source: String, asWritten: Boolean, functions: Map[FunctionReference, String])
```

- Moves together what `ProgramAnalysis.expression`, the run part of `ProgramAnalysis.of` (`python`, `startedMain`,
  `calledAfter`) and `ProgramForUnitTestExecution` do today. `ProgramAnalysis` keeps its facts (diagnostics,
  unknown dependencies, drawing) and reads them from here.
- One module layout for all Python runs: the layout the unit tests need (functions at module level, startup as a
  function, `ProgramForUnitTestExecution.SharedModule`) becomes the layout every converted program runs in, so a
  Pyodide run and a test see the same functions. Python as written keeps running as written.
- `ProgramTest.sharedProgram` becomes a statement about the Python *form* ("run this test on the converted program even
  for Python", for tests that call functions by their translated names); see D4.

### 4. `ProgramRunRequest` and the annotation request

```scala
/** What a run asks for, whatever engine runs it: where it starts and within which limits. */
final case class ProgramRunRequest(entry: ProgramEntry = ProgramEntry.Startup(), limits: ExecutionLimits = ExecutionLimits())

enum AnnotationRequest {
  case OfAnswer                          // a program's own run: Run(ProgramRunRequest()) for every program format
  case Run(run: ProgramRunRequest)       // replaces RunMain and RunProgram
  case RunTest(test: ProgramTest)
  case SimulateFlow(strategy: EvacuationFlowStrategy)
}
```

- **The format chooses the engine, the request says what to run.** `ProgramRunFormat` (static), `PyodideTraceFormat`
  and `ProgramStepsFormat` all take `Run(request)`; there is no engine field that could contradict the format.
  `canonical` maps `OfAnswer` to `Run(ProgramRunRequest())` for all three, so Eva's Run, a green flag
  (`Run(ProgramRunRequest(Startup(Some(main))))`) and graders share records as the static run does today.
- Each program format states which entries it can run (`supports(entry): Either[String, Unit]`) instead of each
  matching all requests by hand. Pyodide first supports `Startup` only, as today; `Call` follows from
  `RunnableProgram` at little cost (D5).
- `ExecutionLimits(steps, commands, callDepth, loopIterations, dataCommands, time: FiniteDuration)` replaces
  `TurtleExecutionLimits`, the Pyodide `timeout`, the stepping `maxSteps` and the harness constants. Each engine reads
  the limits it can enforce (the interpreter the counts, Pyodide `time` and, stepped, `steps`); the harness receives
  its budget from the request instead of the script.

### 5. `ExecutionOutcome` and the result records

```scala
enum ExecutionOutcome derives ReadWriter {
  case Completed
  /** The answer's result: the program cannot be read or started here, raised an error, or failed an assertion. */
  case Unrunnable(reason: String)
  case Failed(reason: String)
  case LimitExceeded(limit: String)
  case Cancelled
}

/** What every run record shares; the Seq of log entries is the console a run shows. */
trait ProgramExecutionRecord {
  def entry: ProgramEntry
  def outcome: ExecutionOutcome
  def log: Vector[ProgramLogEvent]
}
```

- `ProgramRun`, `ProgramTrace` and `ProgramSteps` implement it (`ProgramRun.run` → `request`, `unrunnable` + `status` →
  `outcome`; `ProgramTrace.main` and `ProgramSteps.main` → `entry`). The console
  (`ProgramRunAnnotator.console`, `ProgramTraceSource`) then shows any record the same way instead of converting a
  static run to a trace.
- `TurtleExecutionStatus` becomes `ExecutionOutcome` (it has never been about the turtle); `ProgramExecution` stays the
  interpreter's internal result.
- **One rule for failures:** an outcome is the answer's result and *completes* the annotation, in every engine. Only a
  failure of the execution itself — no worker, a crashed harness, an invalid report — fails the annotation
  (`AnnotationStatus.Failed`), which a forced request retries. A Pyodide program error therefore stops rerunning on
  every Run of an unchanged answer, as the static run already does. Where a time-out belongs is D3.
- The unit-test result keeps its own shape (`passed | failed | error`, observation, drawing) but uses
  `ExecutionOutcome` for "the program did not complete" and `ProgramEntry` for the reported invocation; its
  `BeTestResult.Error` remains only for an invalid test definition.

### Worker contract

`worker.runPython` stays the one generic Python command. Each harness gets a typed payload instead of loose keys:
`UnitTestHarness.Request(program: PythonProgram, tests: String, observe: TestObservations, limits: ExecutionLimits)`,
written into one context entry with its codec and read back as a typed `UnitTestHarness.Report` with upickle. The
hand checks of `ProgrammingTestRunner.decode` become the codec's validation, in one place. The Ultrich demo's
`PythonRunRequest` is a separate product and stays out of scope.

## Migration

Each step is one PR, keeps behaviour and is reviewable on its own:

1. `ExecutionOutcome` (rename of `TurtleExecutionStatus`, plus `Unrunnable`) and `ProgramValue` (merges
   `ProgramArgument` and `Scalar`).
2. `ProgramEntry.Startup(main)`, `ProgramRunRequest`, `ExecutionLimits`; `AnnotationRequest.Run` replaces `RunMain`
   and `RunProgram`; program formats declare `supports`.
3. `RunnableProgram` replaces `ProgramForUnitTestExecution` and the run part of `ProgramAnalysis`.
4. The unit-test harness: typed request and report, invocation as `ProgramEntry`, main method selectable.
5. `ProgramExecutionRecord` and the one failure rule for Pyodide runs; the console shows records directly.
6. The other static startup runs (`programExecution`, `TurtleProgramAnalysis.apply`, the hint scaffolder) go through
   `ProgramRun.of`.

## Decisions (open)

- **D1 Unit tests stay drivers.** A test is not a `ProgramEntry`; it wraps entries (recommended). Alternative: a third
  entry case `Test(code)`, which would let a test pose as a start and mix "where to start" with "what to check".
- **D2 Functions by reference, not by string.** `FunctionReference` (owner, name, parameter count), as main methods
  are `StructurePath`s (recommended); authors keep writing names. Alternative: keep the universal name string, which
  leaves class methods and overloads ambiguous.
- **D3 Time-out.** Recommended: `LimitExceeded("time")`, the answer's result like the step limit, so a program that
  loops forever is not rerun on every Run. Alternative: an execution failure that is retried, since a slow device can
  cause it.
- **D4 Python form of a test.** Recommended: keep the explicit choice (`asWritten` vs converted) on `ProgramTest`, named
  for what it is. Alternative: always run tests on the converted program, which breaks tests that rely on Python
  semantics the BeExpression lacks.
- **D5 Calls in Pyodide.** Recommended: `PyodideTraceFormat` and `ProgramStepsFormat` support `Call` once
  `RunnableProgram` exists (stepping into a test's call in the debugger). Alternative: only `Startup` in Pyodide.
- **D6 Saved data.** `ProgramRun` records (annotation history) and `ProgramDataTestGrader` (`function: String`,
  `arguments: Seq[ProgramArgument]`) are persisted. By the persisted-data policy there are no migration readers: steps
  1, 2 and 5 change these schemas, so existing run records are removed (they are regenerated on the next run), the
  graders are rewritten in the content source, and `PersistedHistorySnapshotSpec` is updated. The one sanctioned
  reader, `GdpDeployedProgram.programTrace`, keeps reading deployed traces and maps them to the new shape
  (`main = None` becomes `entry = Startup()`, a recorded trace `outcome = Completed`). Recommended as stated; the
  alternative, leaving deployed traces unread, would drop the GdP students' console history.
- **D7 Typed requests per format.** `AnnotationFormat[S, R, A]` with its own request type would make a wrong request a
  compile error. Recommended: not now — the annotation framework is shared with the evacuation simulation and the
  change is independent of this one; `supports` covers the program formats.
