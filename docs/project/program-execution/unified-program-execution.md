# Unified program execution: remaining steps

Status: **design**, approved. The model (three axes, one `ProgramRunRecord`, limits and steps in the request, typed
module calls, test verdicts) is implemented and described in the
[execution interface](../../architecture/program-execution-interface.md). One approved step remains.

## One Python runtime for console and tests

Both run the program's execution Python, and the harness records the recording stubs' calls
(`ProgrammingTestRunner.script`'s `_eva_record`) as a drawing's rows. What remains apart:

- Call tracing, the limit counter and the test driver functions (`run_program`, `run_function`) live in the console
  wrapper (`PythonConsoleProgram.wrap`) and the harness script each; they move into one runtime module that both use.
- A failed test holds the program's `ProgramRunRecord` (its outcome and log), so it can show what the program did.
