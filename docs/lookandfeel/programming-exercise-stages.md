# Programming exercise stages: look and rules for learners

How stages of one programming exercise appear to the learner. Model, grading and code locations are in the
[stages architecture](../architecture/programming-exercise-stages.md).

## Look and editor

- A stage's line is the programming line (`ProgrammingExerciseLine`) with the stage's text, the shared program card and
  the stage's check; it looks like any programming task. Where an earlier task of the workbook works on the same
  program, the card is titled “Weiter mit deinem Programm” instead of “Dein Programm” (`Workbook.continuingTasks`).
- A stage may have titled details (description, what is already given, example). In the workbook they are labelled boxes
  between the task and the line; in the editor they are cards below the task.
- A stage offers AI hints on its texts and may have hint cards of its own. Both stand under its line's hint entry and
  are counted per stage, so a hint shown in one stage is not counted in another.
- Edit opens the one editor for the shared exercise for that stage: the side panel shows the stage's text, its details,
  its hints and only its checks.
- `editorConfig` and the starting program belong to the shared exercise; there are no per-stage editor rules.

## Rules

1. No name for stages in the UI: to the learner they are separate tasks.
2. A stage reports the latest answer; an earlier stage broken later shows "versucht" again.
3. All stages are open from the start and can be worked on in any order; the staged descriptions are support, not
   gates.
4. No per-stage editor rules.
5. Each stage is an individual interaction with its own line, so normal content can stand between stages and an author
   may place only some stages of an exercise.
