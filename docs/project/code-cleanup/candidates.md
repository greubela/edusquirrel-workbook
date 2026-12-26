# Code clean-up: open candidates

Status: **to do**. Larger clean-ups found in passes over core, client and tests that are not done yet. Each is a pull
request of its own; check that the candidate still holds before starting.

## Core

- **Phase changes copy every node.** `NormalizeJava`, `AdjustJavaUnsupported` and `AdjustPythonUnsupported` rebuild each
  unchanged node by hand (`case JavaComment(span, text) => JavaComment(span, text)`), because `JavaAstRewrite` and
  `PythonAstRewrite` keep the phase. A generic traversal that only changes the phase type parameter would remove these
  copies in both languages.
- **Reflection helpers copied three times.** `reflections(...)` and `reflectionTable(...)` exist in
  `CreateBlockchainWorkbook`, `CreateImageRecognitionWorkbook` and `CreatePhishingWorkbook` (`workbook/content/wip`);
  one shared helper in the workbook creator would do.
- **`BeDataType`**: one data type ends in a bare `// todo` without saying what is missing.
- **`println` instead of the logger** in `CreatePlantworkshopWorkbook` and throughout the evacuation code
  (`evacuation/…`, `editor/evacuation/…`).
- **Dead evacuation code.** `CachedPathfinding`, `ReveresedCachedPathfinding` and `CachedObjectPoolFactoryMap` are used
  nowhere.

## Tests

- The drawn turtle commands (`state.toBeExpression.turtleCommandExecutionInfo.completedCommands`) are read by hand in
  many specs; one test helper would do.
- `converted(...)` (convert, check nothing is lost, fail otherwise) is written separately in several conversion specs.
