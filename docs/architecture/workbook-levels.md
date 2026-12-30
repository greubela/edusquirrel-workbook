# Workbook levels: one variant of a task per level

A task can be offered in different forms for different learners, for example ordering lines for beginners and writing
the code for advanced learners ([plant workshop](workbooks/plant-workshop.md)). The learner chooses a level once for
the workbook; each such task shows the variant of that level. How the choice looks:
[workbook navigation](../lookandfeel/workbook-navigation.md).

## Rules

- **Level per workbook, variant per task.** A workbook offers levels, like it offers programming languages; a task
  holds one variant per level, and only the chosen level's variant is shown and counted. Workbooks without levels are
  unchanged. It is no "1 of 2" exercise selection: the choice is made once, not per task.
- **Where it is chosen.** Beside the workbook's programming language, in the same way (navigation and settings page);
  shown only when the workbook offers levels.
- **Switching.** Every variant keeps its own answer and history; switching back shows its earlier answer again.
- **Submission review.** It lists only the chosen level's variant, with its level, as progress counts it.
- **No level per class.** Learners choose their level themselves, as their programming language; a teacher's setting
  per class would come for both together.
- **Fixed levels.** One list for all workbooks, so a learner's preference carries across workbooks.

## Structure

- [`WorkbookLevel`](../../modules/core/shared/src/main/scala/it/evadid/workbook/elements/structure/WorkbookLevel.scala)
  (`Entry`, `Advanced`), labels in the language maps. A workbook's `LevelConfig` offers levels with an optional
  default, beside `LanguageConfig`'s programming languages; the opening selection follows the same rule as the
  languages (preference if offered, else default, else first) in one shared helper.
- `UserConfig.preferredLevel`, set from the settings page like `preferredProgrammingLanguage`.
- [`LevelVariants(elementId, variants)`](../../modules/core/shared/src/main/scala/it/evadid/workbook/elements/structure/LevelVariants.scala):
  a structure element (like `ExerciseSelection`) holding one element per level as children. It has no answer of its
  own; each variant keeps its own interactions, answers and histories (no persisted answer data of its own).
- It is one task (`WorkbookSection.tasks`) with one number if its variants hold interactions; variants of content
  alone (a download button per level) are no task. Its progress is the chosen variant's (`InteractionProgress.of`), so
  the functions that list tasks, parts and progress take the chosen level as a parameter.
- Validation at load: one variant per offered level, no level twice, no level the workbook does not offer.
- The client keeps the chosen level beside the language selection (`HomepageInfo.level`, `HomepageControl.level`).
  `LevelVariants` renders every variant once and shows the chosen one, so a variant keeps its state when the level
  changes back. Each variant carries its task's number (`Workbook.taskNumbers`). Reporters exist for the parts of all
  levels (`Workbook.partsOfAllLevels`); a single exercise of any level opens on its own.
- The design workbook's level section shows a task per level.
