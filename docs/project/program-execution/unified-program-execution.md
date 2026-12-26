# Unified program execution: remaining steps

Status: **design**, approved. The model (three axes, one `ProgramRunRecord`, limits and steps in the request, typed
module calls, test verdicts) is implemented and described in the
[execution interface](../../architecture/program-execution-interface.md). One approved step remains.

## One Python runtime for console and tests

The console (`PythonConsoleProgram.wrap`) and the unit-test harness (`ProgrammingTestRunner.script`) each trace calls,
count work and replace `turtle`:

- The harness's turtle vocabulary comes from `SnapBlockCatalog.Primitives`; the console runs execution Python, whose
  recording stubs come from `TurtleOperations` (`ExecutionRecording`). The harness takes the same stubs and records `ModuleCommand`s, so a
  failed test can hold the program's `ProgramRunRecord` (its outcome and log) and show what the program did.
- Call tracing, the limit counter and the test driver functions (`run_program`, `run_function`) move into one runtime
  module that both wrap.
