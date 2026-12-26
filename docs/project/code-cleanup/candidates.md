# Code clean-up: open candidates

Status: **to do**. Larger clean-ups found in passes over core, client and tests that are not done yet; check that a
candidate still holds before starting.

## Client

- **Evacuation grid editor.** The legacy grid editor (`editor/evacuation/grid/…`, `EvaControl`, `ProgramState`) still
  holds mutable `var` state, commented-out code and controllers no page uses; whether it stays at all is open.

## Tests

- Specs that define a local `drawing` (`MonksWorkbookSpec`, `OverloadedMethodsSpec`) and those that read a
  `BeProgram` or pipeline result directly still read `turtleCommandExecutionInfo.completedCommands` by hand; the shared
  helper is `ProgramFixtures.drawing`.
