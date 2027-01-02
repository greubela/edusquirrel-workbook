# Plant workshop: stages and levels

The plant workshop's four code tasks are the stages of one Arduino C sketch, checked by unit tests; beginners order
lines instead, through the [workbook level](../workbook-levels.md). Content and looks:
[plant workshop](../../lookandfeel/workbooks/plant-workshop.md); stages in general:
[programming exercise stages](../programming-exercise-stages.md).

## Structure

| Section | Entry (ordering) | Advanced (stage) | Tests of the stage |
| --- | --- | --- | --- |
| 2 Sensor | lines of `messen()` | write `messen()` | `messen` |
| 3 Moisture | lines of `istTrocken` | write `istTrocken(messwert)` | `messen`, `istTrocken` |
| 4 Pump | lines of `giessen()` | write `giessen()` | the above and `giessen` |
| 5 All together | lines of `loop()` | write `loop()` | all of them |

- One `ProgrammingExercise` "plant-sketch" (Arduino C only), built by
  [CreatePlantworkshopWorkbook](../../../modules/core/shared/src/main/scala/it/evadid/workbook/content/CreatePlantworkshopWorkbook.scala).
  It starts with the constants, `setup()` and empty bodies of the four functions.
- **One function per section.** Each code task is a `LevelVariants`: Entry orders lines (`ReorderInteraction.codeLines`,
  Arduino C), Advanced is a `ProgrammingExerciseStage`. Each stage checks its own tests plus those of the earlier stages.
- **Unit tests on the recording.** Tests call a function with given sensor values and check the recorded Arduino calls,
  not the program text: `run_function(name, arguments, pins={"A0": [300]})`, where a pin answers its values in order.
  The result's `"commands"` holds the recorded Arduino calls as rows, as turtle commands do, e.g.
  `assert run_function("giessen")["commands"] == [["digitalWrite", 8, 1], ["delay", 2000], ["digitalWrite", 8, 0]]`.
  An Arduino C program runs in Pyodide through the library's Python stubs ([Arduino C](../../project/arduino-c/design.md)).
- **Downloads.** [`SketchDownload(elementId, label, name, source)`](../../../modules/core/shared/src/main/scala/it/evadid/workbook/elements/display/SketchDownload.scala)
  is a display element with no answer; each variant holds its own button, enabled once its part is solved. Its source
  is `Reference(sketch, part)`, the section's reference sketch, or `OwnProgram(stage)`, the learner's shared sketch,
  normalized with a warning as [every program download](../programming-project-formats.md#downloads-and-imports), as
  `.ino`. Sections 2 to 4 offer the reference sketch at both levels, since the shared sketch's `loop()` stays empty
  until section 5 and would do nothing on the board; section 5 offers advanced learners their own sketch. Why a
  sketch with a syntax error is not saved stands at the button.
- Wiring slideshows, checklists, safety notes and the test section are content elements.
- `PlantWorkshopStagesSpec` checks that the stages' unit tests fail the starting sketch and pass a solution.
