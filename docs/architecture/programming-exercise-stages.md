# Programming exercise stages: one program, several tasks

A programming exercise that is worked on in stages: one task describes two functions and is solved once the two unit
tests for them pass; a later task continues **the same program** with a new description for a new function and is
solved once its tests pass. The staged descriptions support the learner; the learner writes one program throughout:
there is a single answer state, never a copy handed from one stage to the next. Example: the first section of the test
workbook (`CreateTestWorkbook.stagedLimits`): `minimum` and `maximum`, then, after a text, `clamp`.

To the learner the stages are ordinary separate tasks: there is no "stage" concept in the UI. Each stage is an
interaction of its own with its own line, so normal workbook content can stand between two stages, and an author may
place only some of an exercise's stages in a workbook.

How stages appear to the learner, and the rules for it: [stages look and rules](../lookandfeel/programming-exercise-stages.md).

Related: the [exercise selection](exercise-selection.md) also derives a task's progress from what exercises report
instead of keeping an answer of its own.

## Model: stages share one exercise

[`ProgrammingExerciseStage(elementId, exercise, instructionText, checkedTests, details, hintCards)`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/ProgrammingExerciseStage.scala)
(persisted type `ProgrammingExerciseStage`) is a structure element holding the shared exercise as its child, as an
exercise selection holds its exercises.

- The **shared exercise** is a normal `ProgrammingExercise`: starting program, `editorConfig` and the tests of all its
  stages (`graders.availableGraders`). It owns the one answer, the one history and the one persisted format
  (`ProgrammingExerciseFormat`): no new persisted history data. It is not placed in the workbook
  itself; every stage refers to it, and a saved workbook restores one instance for all of them.
- A **stage** is placed like any interaction, with a line of its own. It has no answer, history or graders of its own:
  its own task text with further texts under headings (`details`, such as a description and an example, which the
  editor shows below the task), the tests it checks, and its hint cards.
- `ProgrammingExerciseStage.part` is the one place deciding what a stage checks: its `checkedTests` plus the exercise's
  checks that hold in every stage (permissions, protected functions, usage limits). The author lists the tests
  explicitly, usually including those of earlier stages, so a stage does not count as solved while it breaks what came
  before; a stage means the same with or without the others in the workbook.
- Validation at load: `checkedTests` nonempty and each names a test of the exercise; the exercise is not read-only and
  has no task text, hint task or hint cards of its own (the stages carry them).
- A workbook element's subtree lists each instance once (`WorkbookElement.allInteractionsInThisInstance`,
  `allChildrenFullSubtree`), so the shared exercise is one interaction with one answer entry, however many stages show
  it.
- A Java answer runs as its shared program, so tests call its methods through `run_function("minimum", [3, 8])["value"]`
  (`sharedProgram = true`, see `ProgrammingUnitTestGrader`).

Why not the alternatives:

- *Each stage its own exercise, the next starting from the previous answer*: two states that diverge as soon as the
  learner goes back; against the single-state requirement.
- *Stages as interactions sharing a serialization key*: two entries under one key would break the instance identity
  `InteractionInfo` relies on.
- *An "at least these tests" grader per stage*: a grader judges an answer and records its result with it; a stage
  grader would only aggregate other graders' results and be a second place deciding "solved".

A stage's single-exercise link (`SingleExercise`) opens the whole shared exercise with all its tests: a stage is no
exercise of its own.

## Graded parts, progress and tasks

A [`GradedPart`](../../modules/core/shared/src/main/scala/it/evadid/workbook/reports/GradedPart.scala) is what is graded on
its own: an interaction with all its graders and scaffolders, or a stage with its exercise and the stage's (`GradedPart.in`).

- Each placed stage is one task (`WorkbookSection.tasks`), like an interaction: inside an exercise container the
  container is the task and has the number, outside one it has none. The shared exercise is no task.
- A part reports on its graders and scaffolders only (`InteractionReport.of(part, history)`); a task's progress is
  `InteractionProgress.of` its parts' progresses (`SectionMenu.partProgresses`). The rail steps through
  `Workbook.partsInReadingOrder`.
- Like every report, a stage's is of the **latest given answer**: if the learner breaks a function of an earlier stage
  while working on a later one, the earlier task turns back to "versucht".
- Every stage is open from the start; stages can be worked on in any order.

## Checking and feedback

- `InteractionController.requestGrading(interaction, graders)` and `FeedbackControl.getOrCalculateGradingOf` grade only
  the requested graders; gradings running for the same answer and graders are shared. Results are recorded per grader
  and answer in the one history, so a stage reuses results another stage recorded for the same answer.
- The client keeps one `GradingReporter` per part (`InteractionReporterRegistry.gradingFor`): a stage's line, rail,
  check button and editor side panel read its report and request its graders.
- Each stage offers AI hints on its own texts, `details` included (`ProgrammingExerciseStage.part`'s scaffolders), judged by its own checks,
  and its hint cards. A scaffolder's reference names its task text, so the one history keeps the stages' hints apart:
  a stage's Tipp row counts and shows its own. The task's chat (`TaskChat.of(part, history)`) is the shared answer's: it
  starts with the stage's text and keeps the hints, questions and replies of earlier stages.
- The attempts a stage's Test row shows count the checks of the shared answer, from every stage.

## Code locations

| Where | What |
| --- | --- |
| `interactions/programming/ProgrammingExerciseStage.scala` | stage element, its graded part, factory, validation |
| `reports/GradedPart.scala`, `InteractionReport.of` | graded parts and their reports |
| `WorkbookSection.tasks`, `Workbook.partsInReadingOrder` | stages as tasks and rail steps |
| `FeedbackControl.getOrCalculateGradingOf`, `InteractionController.requestGrading` | grading a grader subset |
| client: `InteractionReporterRegistry.gradingFor`, `GradingReporter`, `HtmlProgrammingExerciseRenderer.Stage` | stage reporters, line and editor |

## Open points

- **Submission review**: it lists the shared exercise once with all its tests and without the stages' hints, not per stage; open until a review scheme
  needs stages.
- **Hint at the shared program** in a later stage's line ("Setzt dein Programm aus Aufgabe 3.1 fort"): left out
  until there is a subtle design for it (no obvious design option); the author says in the stage's text that
  it continues the program.
