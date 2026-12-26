# Unified program execution

Status: **design**, open for approval. Nothing here is implemented. The three axes are approved.

The workbook runs a student's program in four ways. The [execution interface](../../architecture/program-execution-interface.md)
gives them shared types for the entry, the request and the outcome, but each way still resolves its entry, applies its
limits, instruments Python and records its result in its own way. This design proposes one execution model in which
the four ways differ only along three explicit axes.

## Current state

| | Static ("simulator") | Pyodide console | Pyodide steps (full trace) | Unit test |
| --- | --- | --- | --- | --- |
| Annotator | `ProgramRunAnnotator` | `PyodideTraceAnnotator` | `PyodideStepsAnnotator` | `ProgramTestAnnotator` |
| Format / record | `ProgramRunFormat` / `ProgramRun` | `PyodideTraceFormat` / `ProgramTrace` | `ProgramStepsFormat` / `ProgramSteps` | `ProgramTestRunFormat` / `ProgramTestRun` |
| Preparation | `RunnableProgram.expression` | worker `programAnalysis` (whole analysis, incl. a static run) → `.python` | as console | `RunnableProgram.testModule` |
| Entry resolution | `ProgramRunRequest.normalized` (first main → `None`) | `ProgramTraceAnnotator.entryOf` (first main → `Some`) + `unrunnable` | as console | none (harness `run_program`/`run_function`) |
| Limits | `ExecutionLimits` in the request | annotator `timeout` | annotator `timeout`, `maxSteps` | hard-coded `budget` in the harness script |
| Python instrumentation | – | `PythonConsoleProgram.wrap` (turtle stub, call profile) | same, plus `settrace` steps | own harness: own turtle stub (`SnapBlockCatalog`), own `settrace` budget, own call tracing |
| Turtle commands | typed `ModuleCommand` | text `Turtle -> forward(100)` | text, parsed back by regex (`ProgramSteps.turtleCommand`) | rows of Snap primitives |
| Result vocabulary | `ExecutionOutcome` | `ExecutionOutcome` | `ExecutionOutcome` | `status`/`reason` strings → `BeTestResult` |

### Where the structure breaks the repository rules

1. **Entry resolution in five places** (*one place per rule*): `RunnableProgram.of`, `ProgramRunRequest.normalized`,
   `ProgramTraceAnnotator.entryOf`/`unrunnable`, `ProgramRunAnnotator.console` and `AnnotationFormat.ProgramRunFormat.runOf`.
   The same startup run is recorded as `Startup(None)` statically and as `Startup(Some(first))` in Pyodide.
2. **Three limit vocabularies** (*one way to do a thing*): `ExecutionLimits` for the interpreter, constructor parameters
   of the Pyodide annotators, and a budget inside the harness script. Only the first is part of the request, so two
   runs with different limits cannot be told apart.
3. **Two Python instrumentations** (*one way*): the console wrapper and the unit-test harness each replace `turtle`,
   trace calls and count work, with different turtle vocabularies.
4. **Typed data becomes text and is parsed back**: Pyodide logs turtle calls as display text, which `ProgramSteps`
   decodes with a regular expression; the static run turns typed commands into the same text for the console, and the
   console flattens `LimitExceeded`/`Cancelled` into `Failed(text)`.
5. **Steps are a second format of the same run**: `ProgramSteps` and `ProgramTrace` differ only in how much the run
   records, yet have their own format, empty value, `answers` and record type.
6. **Pyodide preparation detours through the analysis**: the annotator asks the worker for a whole `ProgramAnalysis`,
   which also runs the static interpreter, only to read its Python text.
7. **Unit tests do not follow the failure rule**: a program that exceeds the harness budget or whose invocation fails
   is `BeTestResult.Error`, which fails the annotation and reruns on every forced grading; in the console the same
   program is the answer's result (`Failed`, `TimedOut`). The step limit is reported as `Failed`, not `LimitExceeded`.
8. **The runner setting maps to formats in the client** (`ProgramTraceSource.format`), a core rule outside core.

## Proposed model

A run is fully described by three orthogonal choices, and all four ways become combinations of them:

| Axis | Values | Chosen by |
| --- | --- | --- |
| **Engine** | `Static` (BeExpression interpreter), `Pyodide` | the annotation format (one per engine), as today |
| **Depth** | `Console` (output, errors, calls), `Steps` (plus each line with its variables) | the request |
| **Driver** | the program's own entry, or a unit test driving entries | the request (`Run` vs. `RunTest`) |

Besides the three axes, every run records **what it called**: its `ProgramEntry`, either the startup at a named main
method or the call of a function with its arguments (`Call(function, arguments)`). A unit test records the entry of
each invocation it made in the same type.

```
                      ┌──────────────────────────┐
AnnotationRequest ──► │ RunnableProgram.of(state, │  one preparation, one entry resolution
 Run(request)         │   request)               │
 RunTest(test, limits)└────────────┬─────────────┘
                                   │ ResolvedRun(entry, limits, depth, form)
                   ┌───────────────┴───────────────┐
                   ▼                               ▼
          Static engine                     Pyodide engine (worker `runProgram`)
          BeProgramInterpreter              eva_runtime.py: one turtle stub, one call
                                            tracer, one limit counter, optional steps,
                                            optional test driver
                   │                               │
                   └───────────────┬───────────────┘
                                   ▼
                  ProgramRunRecord(entry, outcome, log, steps, result)
                  ProgramTestRun(test, verdict, run: ProgramRunRecord)
```

### Types

```scala
enum TraceDepth { case Console, Steps }

/** All limits of a run, whatever engine runs it; each engine enforces those it can measure. */
final case class ExecutionLimits(
    maxSteps: Int, maxCommands: Int, maxCallDepth: Int, maxLoopIterations: Int, maxDataCommands: Int,
    maxLines: Int,            // executed lines (Pyodide; the steps limit of a stepped run)
    maxOutput: Int,           // characters written
    time: FiniteDuration)     // wall time (Pyodide)

final case class ProgramRunRequest(entry: ProgramEntry, limits: ExecutionLimits, depth: TraceDepth = TraceDepth.Console)

/** The one record of a run of any engine and depth. */
final case class ProgramRunRecord(
    request: ProgramRunRequest,           // resolved: entry names its main, or the function and arguments called
    outcome: ExecutionOutcome,
    log: ProgramLog,                      // typed events, bounded as ProgramTrace is today
    steps: Vector[ProgramStep],           // empty unless depth = Steps
    result: Option[CallResult])           // return value and argument lists of a Call entry

enum ProgramLogEvent {                    // typed; console text is derived when shown
  case Output(text: String); case Error(text: String); case Warning(text: String)
  case Module(command: ModuleCommand)     // turtle and other predefined modules, as the interpreter records them
  case Call(function: FunctionReference, arguments: Seq[String])  // the program's own calls
}
```

- `ProgramRun`, `ProgramTrace` and `ProgramSteps` merge into `ProgramRunRecord`; `executedCalls` derives from the
  log's `Call` events, so the static interpreter logs the program's calls as Pyodide does.
- `ProgramTestRun` keeps the test's verdict and holds the program's `ProgramRunRecord` (its outcome and log), so a
  failed test can show what the program did.

### Rules

1. **One entry resolution.** `RunnableProgram.of(state, request)` resolves the entry once and returns the request as it
   is recorded: a startup run always names the main method it ran (`Startup(Some(main))`, `None` only for programs
   without one). Formats' `empty`, `answers` and `canonical`, the console's start notes and the records read it from
   there; `normalized`, `entryOf` and `unrunnable` disappear.
2. **Steps are a depth, not a format.** The console and the debugger request the same format with different depths;
   the debugger's request is `Run(request.copy(depth = Steps))`. The format allows runs of different requests side by
   side (`concurrentRequests`), bounded by `maxConcurrentRuns`. A depth an engine cannot record is `Unrunnable` with a
   reason (static steps, and Pyodide steps of converted programs, whose lines are not the student's).
3. **Limits are part of the request.** Annotators lose their `timeout`/`maxSteps` parameters; exercises configure
   limits through the request (`ProgrammingEditorConfig.debugSteps` sets `maxLines` of the steps request). Exceeding
   any limit is `LimitExceeded`, a time limit `TimedOut`, in every engine and in tests.
4. **One Python runtime.** One Python module (`eva_runtime`, generated in one Scala place) provides the turtle stub,
   call tracing, limit counting, optional stepping and the test driver functions `run_program()` and
   `run_function(name, args)`. The console runs `runtime.run(entry)`, a test runs its code with the driver functions
   bound. The console and test **layouts** stay separate (the test module keeps functions at module level), only the
   runtime is shared. Turtle calls are recorded by `TurtleOperations` names as typed commands; the regex decoding goes.
5. **One worker command for Pyodide runs.** `worker.runProgram(state, request | test)` prepares with `RunnableProgram`
   and runs on the isolated worker; Pyodide runs no longer request a `ProgramAnalysis`.
6. **One failure rule, also for tests.** A test verdict is `Passed | Failed(why)`, where `why` is a failed assertion
   or the program's own outcome (`Failed`, `LimitExceeded`, `TimedOut`, `Unrunnable`). Only a failure of the
   execution itself (no worker, an invalid harness report, an invalid test definition) fails the annotation and retries.
   The harness report is a typed case class read through `JsonText`; `ProgrammingTestRunner.decode` goes.
7. **Engine choice in core.** `ProgramRunner` (the user's setting) names its format in core (`ProgramRunner.format`).

### What does not change

- One format per engine, one `AnnotationRequest` for all formats; a unit test is a driver, not an entry; separate
  console and test layouts; `RunnableProgram` as the one preparation; drawings stay static (`ProgramAnalysis.turtle`).

## Decisions

Each needs approval; the recommendation is marked.

| # | Question | Options | Recommendation |
| --- | --- | --- | --- |
| D1 | Steps as own format or as depth of the request? | a) depth (rule 2) · b) keep `ProgramStepsFormat` | **a**: removes a format, its record and its `answers`; static steps can follow without a third format. |
| D2 | How is the default main recorded? | **Decided: a)** always explicit (rule 1). | |
| D3 | One limits type for all engines, in the request? | a) yes (rule 3) · b) keep engine-specific limits | **a**: answers the open point "limits"; runs with different limits become different annotations. |
| D4 | One record type? | **Decided: a)** `ProgramRunRecord` with typed log. | |
| D9 | One record or two variants, by whether the steps were requested? | a) one case class, `steps: Option[Vector[ProgramStep]]`, `Some` exactly for depth `Steps` · b) `enum ProgramRunRecord { case Console(…); case Traced(…, steps) }` | **b**: a reader that needs steps (the debugger) gets them from the type, not from an invariant between two fields; both cases share entry, outcome and log, so the console renders either. |
| D5 | One Python runtime for console, steps and tests? | a) yes (rule 4) · b) keep the harness separate, only type its report | **a**: removes the second turtle stub and budget; tests gain the console's limits and log. |
| D6 | Program errors and limits in tests: verdict or execution failure? | a) verdict `Failed(outcome)` (rule 6) · b) keep `Error` | **a**: an endless loop in a test is then a failed test that is not rerun on every grading. **Changes grading behaviour.** |
| D7 | Calls in Pyodide (`ProgramEntry.Call`)? | a) support, the runtime has `run_function` anyway · b) leave unrunnable until a caller needs it | **b**: no consumer yet (*clear behavior*); the runtime makes it a small step later. |
| D8 | Saved run records of the old shapes? | a) not read; runs are recomputed · b) migrate on read | **a**: runs are derived annotations; the GdP reader for deployed traces stays. `AnnotationRecord`'s codec throws on an unknown format or shape today, so reading a history must skip such records (one rule in the history reader). |

## Migration (one PR each, after approval)

1. Entry resolution in `RunnableProgram` (D2), runner mapping into core.
2. Limits in the request (D3); annotator parameters go.
3. Worker command `runProgram`; Pyodide no longer requests the analysis.
4. Typed log events and `ProgramRunRecord` (D4, D8); steps as depth (D1).
5. Shared Python runtime, typed harness report, test verdicts (D5, D6).
6. Rewrite [execution interface](../../architecture/program-execution-interface.md) and
   [program analysis and execution](../../architecture/program-analysis-and-execution.md) as descriptions; remove this file.

## Open

- **Static run twice**: `ProgramAnalysis.of` runs the startup run for the drawing and `ProgramRunAnnotator` runs it
  again for the console and graders. Sharing one result needs the analysis and the annotation to meet in one cache;
  not part of this design.
- **Main method for unit tests**: `run_program()` could take a main; left out until a test needs it.
- **Static steps**: the interpreter could record steps for Java and Snap debuggers; rule 2 leaves room for it.
