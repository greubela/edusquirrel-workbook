# Unified program execution: remaining steps

Status: **design**, approved. The model (three axes, one `ProgramRunRecord`, limits and steps in the request, typed
module calls, test verdicts) is implemented and described in the
[execution interface](../../architecture/program-execution-interface.md). Two approved steps remain.

## Tests choose a main

`run_program(main=None)` takes a main method by its label (`"Game.main"`), resolved by `RunnableProgram` like any
startup entry; the reported invocation names it (`Startup(Some(path))`). Today the harness runs the default main.

## One Python runtime for console and tests

The console (`PythonConsoleProgram.wrap`) and the unit-test harness (`ProgrammingTestRunner.script`) each trace calls,
count work and replace `turtle`:

- The harness's turtle vocabulary comes from `SnapBlockCatalog.Primitives`; the console's recording stubs come from
  `TurtleOperations` (`PythonModuleStubs`). The harness takes the same stubs and records `ModuleCommand`s, so a
  failed test can hold the program's `ProgramRunRecord` (its outcome and log) and show what the program did.
- Call tracing, the limit counter and the test driver functions (`run_program`, `run_function`) move into one runtime
  module that both wrap.
- Optionally the recording stubs become a reported pattern of the conversion pipeline (`execution-recording` in
  `ProgrammingStateConverter.executionModule`). The runtime prelude currently binds them for both Python as written
  and converted Python without changing the program text, which follows aliases (`from turtle import *`,
  `t = turtle.Turtle()`) that rewriting call sites cannot.
