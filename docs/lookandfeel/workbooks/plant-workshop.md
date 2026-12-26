# Plant workshop workbook

The Girls' Day plant-watering workshop is a native workbook at
`homepage/workbook/plant/`, built by
[CreatePlantworkshopWorkbook.scala](../../../modules/core/shared/src/main/scala/it/evadid/workbook/content/CreatePlantworkshopWorkbook.scala).
Seven sections lead from motivation and wiring through sensor, moisture and pump to the complete
system, testing and a bonus, combining checklists, slideshows, code tasks and Arduino downloads.

Code tasks use `CodeTaskToggle`: ordering tasks for beginners, code templates with requirements for
advanced learners. `TODO_*` markers in the templates are deliberate gaps for learners. Texts live in
`resources/languageMaps/eva/plantWorkshop/`; the workbook uses the shared workbook styles.
The [Arduino reference sketch](plant-workshop-arduino-reference.ino) is the subject-matter reference.

`coreJVM/testOnly *WorkbookDefinitionsSpec` checks the workbook's serialization; hardware behavior
and didactic parity need a manual run.
