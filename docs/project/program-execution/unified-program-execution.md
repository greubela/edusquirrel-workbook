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
| **Steps** | without (output, errors, calls) or with each line and its variables (`recordSteps`) | the request |
| **Driver** | the program's own entry, or a unit test driving entries | the request (`Run` vs. `RunTest`) |

Besides the three axes, every run records **what it called**: its `ProgramEntry`, either the startup at a named main
method or the call of a function with its arguments (`Call(function, arguments)`). A unit test records the entry of
each invocation it made in the same type.

```
                      ┌──────────────────────────┐
AnnotationRequest ──► │ RunnableProgram.of(state, │  one preparation, one entry resolution
 Run(request)         │   request)               │
 RunTest(test, limits)└────────────┬─────────────┘
                                   │ ResolvedRun(entry, limits, recordSteps, form)
                   ┌───────────────┴───────────────┐
                   ▼                               ▼
          Static engine                     Pyodide engine (worker `runProgram`)
          BeProgramInterpreter              execution Python (pipeline: recording stubs)
                                            + runtime: call tracer, limit counter,
                                            optional steps, optional test driver
                   │                               │
                   └───────────────┬───────────────┘
                                   ▼
                  ProgramRunRecord(request, outcome, log, [steps], result)
                  record.commands(BeModules.Turtle): Vector[TurtleCommand]
                  ProgramTestRun(test, verdict, run: ProgramRunRecord)
```

### Types

```scala
/** All limits of a run, whatever engine runs it; each engine enforces those it can measure. */
final case class ExecutionLimits(
    maxSteps: Int, maxCommands: Int, maxCallDepth: Int, maxLoopIterations: Int, maxDataCommands: Int,
    maxLines: Int,            // executed lines (Pyodide; the steps limit of a stepped run)
    maxOutput: Int,           // characters written
    time: FiniteDuration)     // wall time (Pyodide)

final case class ProgramRunRequest(entry: ProgramEntry, limits: ExecutionLimits, recordSteps: Boolean = false)

/** The one record of a run of any engine, with or without steps. */
final case class ProgramRunRecord(
    request: ProgramRunRequest,           // resolved: entry names its main, or the function and arguments called
    outcome: ExecutionOutcome,
    log: ProgramLog,                      // typed events, bounded as ProgramTrace is today
    steps: Vector[ProgramStep],           // empty unless recordSteps
    result: Option[CallResult])           // return value and argument lists of a Call entry

enum ProgramLogEvent {                    // typed; console text is derived when shown
  case Module(command: ModuleCommand)     // a call of a predefined module (BeModule): output, turtle, …
  case Call(function: FunctionReference, arguments: Seq[String])  // the program's own calls
  case Error(text: String); case Warning(text: String)
}

trait ProgramExecutionRecord {            // shared by both record variants (D9)
  def request: ProgramRunRequest; def outcome: ExecutionOutcome; def log: ProgramLog
  /** Every call of `module` the run made, typed: `commands(BeModules.Turtle)` gives the `TurtleCommand`s. */
  def commands[C](module: BeModule[C]): Vector[C] = log.modules.flatMap(module.command)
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
2. **Steps are a flag of the request, not a format.** The console and the debugger request the same format;
   the debugger's request is `Run(request.copy(recordSteps = true))`. The flag is part of the request, so a console run never records steps; only the debugger's request pays for them, as today. The format allows runs of different requests side by
   side (`concurrentRequests`), bounded by `maxConcurrentRuns`. Steps an engine cannot record is `Unrunnable` with a
   reason (static steps, and Pyodide steps of converted programs, whose lines are not the student's).
3. **Limits are part of the request.** Annotators lose their `timeout`/`maxSteps` parameters; exercises configure
   limits through the request (`ProgrammingEditorConfig.debugSteps` sets `maxLines` of the steps request). Exceeding
   any limit is `LimitExceeded`, a time limit `TimedOut`, in every engine and in tests.
4. **Execution Python is a pipeline step.** What the program's code must look like to run observably is a conversion
   of program code, so it lives in the conversion pipeline as explicit, reported patterns, not in a run wrapper
   ([execution Python](#execution-python)). What remains at run time is observation that does not change the code:
   call tracing, steps, limit counting and the test driver functions, in one runtime module shared by console and tests.
5. **One worker command for Pyodide runs.** `worker.runProgram(state, request | test)` prepares with `RunnableProgram`
   and runs on the isolated worker; Pyodide runs no longer request a `ProgramAnalysis`.
6. **One failure rule, also for tests.** A test verdict is `Passed | Failed(why)`, where `why` is a failed assertion
   or the program's own outcome (`Failed`, `LimitExceeded`, `TimedOut`, `Unrunnable`). Only a failure of the
   execution itself (no worker, an invalid harness report, an invalid test definition) fails the annotation and retries.
   The harness report is a typed case class read through `JsonText`; `ProgrammingTestRunner.decode` goes.
7. **Engine choice in core.** `ProgramRunner` (the user's setting) names its format in core (`ProgramRunner.format`).

### Execution Python

Every predefined module is a `BeModule[C]` whose functions carry a `BeIntrinsic`; the interpreter records each call as
a typed `ModuleCommand`, and `BeModule.command` reads a module's own commands from them. Pyodide reaches the same
result if the Python it runs calls recording stubs instead of the real functions:

- `ProgrammingStateConverter.executionModule(program, entry)` replaces `runnableModule` and extends its existing step
  (`RunnableSource`, which already makes foreign source raise `_eva_not_supported`). Pattern **`execution-recording`**:
  each call of a module function (`BeDefineFunction.intrinsic` of a `BeModule`) is written as a call of that module's
  recording stub, e.g. `forward(100)` → `_eva_turtle.forward(100)`. The stubs are generated from the module's own
  table (`TurtleOperations`; the harness's `SnapBlockCatalog` names go) and log the call as the `ModuleCommand` codec's
  JSON, so Pyodide and the interpreter record the same typed commands.
- **Python as written** keeps its text: rewriting call sites cannot follow aliases (`from turtle import *`,
  `t = turtle.Turtle()`, `p = print`). The same step instead leads the module with a generated prelude that binds the
  module names (`turtle` in `sys.modules`) to the same stubs. Both forms come from one table and report the same pattern.
- **Output needs no stub:** the worker's stdout and stderr streams already see every route (`print`, `sys.stdout.write`);
  the runtime records stream text as `ModuleCommand.System(PrintToOut | PrintToErr)`.
- What a module call the stub cannot represent does (a turtle method without an operation) is recorded as
  `TurtleCommand.Unsupported`, as the interpreter records it.

### What does not change

- One format per engine, one `AnnotationRequest` for all formats; a unit test is a driver, not an entry; separate
  console and test layouts; `RunnableProgram` as the one preparation; drawings stay static (`ProgramAnalysis.turtle`).

## Decisions

Each needs approval; the recommendation is marked.

| # | Question | Options | Recommendation |
| --- | --- | --- | --- |
| D1 | Steps as own format or as a flag of the request? | a) flag `recordSteps` (rule 2; not "trace", which already names the console log) · b) keep `ProgramStepsFormat` | **a**: removes a format, its record and its `answers`; static steps can follow without a third format. |
| D2 | How is the default main recorded? | **Decided: a)** always explicit (rule 1). | |
| D3 | One limits type for all engines, in the request? | **Decided: a)** yes (rule 3). | |
| D4 | One record type? | **Decided: a)** `ProgramRunRecord` with typed log. | |
| D5 | How does Pyodide record module calls? | **Decided: a)** execution Python as a pipeline step with recording stubs, a generated prelude for Python as written (rule 4). | |
| D6 | Program errors and limits in tests: verdict or execution failure? | **Decided: a)** verdict `Failed(outcome)` (rule 6): an error is only what kept the test from a valid result; an endless loop is a fault of the program, not of finding the result. | |
| D7 | Calls in Pyodide (`ProgramEntry.Call`)? | a) support, the runtime has `run_function` anyway · b) leave unrunnable until a caller needs it | **b**: no consumer yet (*clear behavior*); the runtime makes it a small step later. |
| D8 | Saved run records of the old shapes? | a) not read; runs are recomputed · b) migrate on read | **a**: runs are derived annotations; the GdP reader for deployed traces stays. Precondition: every history read skips events it cannot read, event by event. IndexedDB and the relational layout do (one record or row per event); the shared history codec (`InteractionFormat.historyReadWriter`), used by the blob layout, localStorage and transported envelopes, decodes all events at once, so one unreadable event fails the whole history, and the blob layout then replaces it. Making that codec skip unreadable events, while stores that rewrite a whole history keep their JSON, is a design of its own. |
| D9 | One record or two variants, by whether the steps were requested? | a) one case class, `steps: Option[Vector[ProgramStep]]`, `Some` exactly for `recordSteps` · b) `enum ProgramRunRecord { case Console(…); case Stepped(…, steps) }` | **b**: a reader that needs steps (the debugger) gets them from the type, not from an invariant between two fields; both cases share entry, outcome and log, so the console renders either. |

## Migration (one PR each, after approval)

1. Entry resolution in `RunnableProgram` (D2), runner mapping into core.
2. Limits in the request (D3); annotator parameters go.
3. Worker command `runProgram`; Pyodide no longer requests the analysis.
4. Typed log events and `ProgramRunRecord` (D4, D8); steps as a request flag (D1).
5. Execution Python step with recording stubs; shared runtime for console and tests, typed harness report, test verdicts (D5, D6).
6. Rewrite [execution interface](../../architecture/program-execution-interface.md) and
   [program analysis and execution](../../architecture/program-analysis-and-execution.md) as descriptions; remove this file.

## Open

- **Static run twice**: `ProgramAnalysis.of` runs the startup run for the drawing and `ProgramRunAnnotator` runs it
  again for the console and graders. Sharing one result needs the analysis and the annotation to meet in one cache;
  not part of this design.
- **Main method for unit tests**: `run_program()` could take a main; left out until a test needs it.
- **Static steps**: the interpreter could record steps for Java and Snap debuggers; rule 2 leaves room for it.
