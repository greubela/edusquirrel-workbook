# Plant workshop on stages and levels

Status: **design**. Decisions E2 to E5, N1 to N3 and P1 to P4 are made.

Goal: the plant workshop's four code tasks stop being toggles between ordering and free text with a text search as the
check. They become the stages of one Arduino C sketch, checked by unit tests. Beginners order lines instead, through
the workbook level.

## Made decisions

- **E2 One function per section.** The shared sketch has `messen()` (section 2), `istTrocken(messwert)` (3), `giessen()`
  (4) and `loop()` (5). Each stage checks its own tests plus those of the earlier stages.
- **E3 Unit tests on the recording.** Tests call a function with given sensor values and check the recorded Arduino
  calls. The text search (`AdvancedCodeRequirement`) goes away.
- **E4 Level instead of toggle.** The workbook offers Entry and Advanced. Each code task is a `LevelVariants`: Entry
  orders lines (`ReorderInteraction.codeLines`, Arduino C), Advanced is a `ProgrammingExerciseStage`.
- **E5 Download of the own program.** The download button is a display element with no answer. It downloads the
  learner's shared sketch as `.ino` once the stage is solved.

## Structure

| Section | Entry (ordering) | Advanced (stage) | Tests of the stage |
| --- | --- | --- | --- |
| 2 Sensor | lines of `messen()` | write `messen()` | `messen` |
| 3 Moisture | lines of `istTrocken` | write `istTrocken(messwert)` | `messen`, `istTrocken` |
| 4 Pump | lines of `giessen()` | write `giessen()` | the above and `giessen` |
| 5 All together | lines of `loop()` | write `loop()` | all of them |

- One `ProgrammingExercise` "plant-sketch" (Arduino C only). It starts with the constants, `setup()` and empty bodies of
  the four functions.
- Wiring slideshows, checklists, safety notes and the test section stay as they are.
- Removed: `CodeTaskToggleInteraction`, `SketchDownloadInteraction`, their formats, renderers and `AdvancedCodeRequirement`.

## Decisions P1 to P4

- **P1 Arduino in unit tests first (own PR, decided).** Unit tests run in Python (Pyodide). An Arduino C program runs there only
  once the library has Python stubs. As agreed with the Python execution thread, those stubs come in a PR of their own
  after PR 1158. The workbook rebuild waits for it.
- **P2 What a test sees (decided).** `run_function(name, arguments, pins={"A0": [300]})`. A pin answers its values in order
  (S-A3). The result's `"commands"` holds the recorded Arduino calls as rows, e.g. `["digitalWrite", 8, 1]`, the same as
  turtle commands. Example: `assert run_function("giessen")["commands"] == [["digitalWrite", 8, 1], ["delay", 2000],
  ["digitalWrite", 8, 0]]`.
- **P3 Download on Entry (decided).** On Entry there is no own program. The button downloads the section's reference sketch once
  the ordering is solved.
- **P4 Download element (decided).** `SketchDownload(elementId, source)` is a display element. Its source is either
  `OwnProgram(stage)` or `Reference(sketch, part)`, and it is enabled once that part is solved. Each variant holds its own
  button.
