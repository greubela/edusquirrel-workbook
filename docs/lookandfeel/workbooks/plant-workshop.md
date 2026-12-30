# Plant workshop workbook

The Girls' Day plant-watering workshop is a native workbook at
`homepage/workbook/plant/`, built by
[CreatePlantworkshopWorkbook.scala](../../../modules/core/shared/src/main/scala/it/evadid/workbook/content/CreatePlantworkshopWorkbook.scala).
Seven sections lead from motivation and wiring through sensor, moisture and pump to the complete
system, testing and a bonus, combining checklists, slideshows, code tasks and Arduino downloads.
Stages, levels and unit tests per section: [plant workshop architecture](../../architecture/workbooks/plant-workshop.md).

The workbook has the levels Entry and Advanced. Each code section has one task in two variants: at Entry
level the learner orders the section's lines; at Advanced level the learner writes the section's function
(`messen`, `istTrocken`, `giessen`, `loop`) as a stage of one Arduino C exercise, checked by unit tests on
the recorded run. Each stage checks its own tests and those of the earlier stages. Below each task a
`SketchDownload` button saves the sketch once the task is solved: the section's reference sketch, and in the
last code section at Advanced level the learner's own program (before it, the own sketch's `loop()` is still empty). Texts live in
`resources/languageMaps/eva/plantWorkshop/`; the workbook uses the shared workbook styles.
The [Arduino reference sketch](plant-workshop-arduino-reference.ino) is the subject-matter reference.

`coreJVM/testOnly *WorkbookDefinitionsSpec` checks the workbook's serialization; hardware behavior
and didactic parity need a manual run.
