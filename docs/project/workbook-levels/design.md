# Workbook levels: one variant of a task per level

Status: **design**. Decisions E4, N1 to N3, S-N1 and S-N2 are made.

Goal: a task can be offered in different forms for different learners, for example ordering lines for beginners and
writing the code for advanced learners (plant workshop). The learner chooses a level once for the workbook; each such
task shows the variant of that level.

## Decisions

- **E4 Level per workbook, variant per task.** A workbook offers levels, like it offers programming languages; a task
  holds one variant per level, and only the chosen level's variant is shown and counted. Workbooks without levels are
  unchanged. Not an "1 of 2" exercise selection: the choice is made once, not per task.
- **N1 Where it is chosen.** Beside the workbook's programming language, in the same way (navigation and settings
  page); shown only when the workbook offers levels.
- **N2 Switching.** Every variant keeps its own answer and history. Only the chosen level's variant is shown and
  counted; switching back shows its earlier answer again.
- **S-N1 Submission review.** It lists only the chosen level's variant, with its level, as progress counts it (N2).
- **S-N2 No level per class for now.** Learners choose their level themselves, as their programming language; a
  teacher's setting per class would come for both together.
- **N3 Fixed levels.** One fixed list for all workbooks (an enum, labels in the language maps); a workbook chooses
  from it, as from the languages, so a learner's preference carries across workbooks.

## Architecture

- `WorkbookLevel` (core enum, for example `Entry`, `Advanced`), labels in the language maps.
- The workbook's metadata offers levels with an optional default, beside `LanguageConfig`'s programming languages;
  the opening selection follows the same rule as the languages (preference if offered, else default, else first),
  in one shared helper, not a copy of `LanguageConfig.preferred`.
- `UserConfig.preferredLevel`, set from the settings page like `preferredProgrammingLanguage`.
- `LevelVariants(elementId, variants)`: a structure element (like `ExerciseSelection`) holding one element per level
  as children. It has no answer of its own; each variant keeps its own interactions, answers and histories (no new
  persisted answer data).
- It is one task (`WorkbookSection.tasks`) with one number, if its variants hold interactions; variants of content alone
  (a download button per level) are no task. Its progress is the chosen variant's
  (`InteractionProgress.of`), so the functions that list tasks, parts and progress take the chosen level as a
  parameter; without levels nothing changes.
- Validation at load: one variant per offered level, no level twice, no level the workbook does not offer.
- The client keeps the chosen level beside the language selection (`HomepageInfo.level`, `HomepageControl.level`).
  `LevelVariants` renders every variant once and shows the chosen one, so a variant keeps its state when the level
  changes back. Each variant carries its task's number (`Workbook.taskNumbers`). Reporters exist for the parts of all
  levels (`Workbook.partsOfAllLevels`); a single exercise of any level opens on its own.
- The design workbook's last section shows a task per level.
