# Programming exercise stages: look and rules for learners

How stages of one programming exercise appear to the learner. Model, grading and code locations are in the
[stages architecture](../architecture/programming-exercise-stages.md).

## Look and editor

- A stage's line is the programming line (`ProgrammingExerciseLine`) with the stage's text, the shared program card and
  the stage's check; it looks like any programming task.
- Edit opens the one editor for the shared exercise for that stage: the side panel shows the stage's text and only its
  checks.
- `editorConfig` and the starting program belong to the shared exercise; there are no per-stage editor rules.

## Rules

1. No name for stages in the UI: to the learner they are separate tasks.
2. A stage reports the latest answer; an earlier stage broken later shows "versucht" again.
3. All stages are open from the start and can be worked on in any order; the staged descriptions are support, not
   gates.
4. No per-stage editor rules.
5. Each stage is an individual interaction with its own line, so normal content can stand between stages and an author
   may place only some stages of an exercise.
