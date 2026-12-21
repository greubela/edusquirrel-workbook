# Programming exercise stages: one program, several tasks

Status: **design, not agreed**. Proposed on 21.12.2026 in the project thread "Zwischenschritte in Programmier-Aufgaben
entwerfen"; revised the same day after Andre's answers (see [Decisions](#decisions)). Nothing of it is implemented.

## Goal

A programming exercise that is worked on in stages: one task describes two functions and is solved once the two unit
tests for them pass; a later task continues **the same program** with a new description for a new function and is
solved once its tests pass. The staged descriptions support the learner; the learner writes one program throughout:
there is a single answer state, never a copy handed from one stage to the next.

To the learner the stages are ordinary separate tasks: there is no "stage" concept in the UI. Each stage is an
interaction of its own with its own line, so normal workbook content can stand between two stages, and an author may
place only some of an exercise's stages in a workbook.

Related: the [exercise selection](exercise-selection.md) also derives a task's progress from what exercises report
instead of keeping an answer of its own.

## Proposal

### Model: stages share one exercise

```scala
final case class ProgrammingExerciseStage(override val elementId: String, exercise: ProgrammingExercise,
    instructionText: LanguageMapContentId, checkedTests: Seq[String]) // test IDs of the exercise
```

- The **shared exercise** is a normal `ProgrammingExercise`: starting program, `editorConfig` and the tests of all its
  stages (`graders.availableGraders`). It owns the one answer, the one history and the one persisted format
  (`TurtleRecreateShapeInteractionFormat`, unchanged): no new persisted history data. It is not placed in the
  workbook's content itself; it is defined once and referenced by its stages (the element factory resolves every
  reference to the same instance, `getAndResolveWorkbookElement`).
- A **stage** (persisted element type literal `ProgrammingExerciseStage`) is placed in a section like any interaction
  and has a line of its own. It has no answer, history or graders of its own: it is a view of the shared exercise with
  its own task text and the tests it checks.
- `ProgrammingExerciseStage.graders` is the one place deciding what a stage checks: its `checkedTests` plus the
  exercise's always-on graders (permissions, protected functions, usage limits). The author lists the tests explicitly,
  usually including those of earlier stages, so a stage does not count as solved while it breaks what came before.
  There is no implicit order between stages: a stage means the same with or without the others in the workbook.
- Validation at load: `checkedTests` nonempty and each names a test of the exercise; the exercise is not read-only and
  has no `instructionText` of its own (the stages carry the texts: one place per text); an exercise referenced by stages
  is not also placed as an interaction itself.

### One answer for several elements

Today `InteractionInfo` keys each entry by `keyForSerialization` and the interaction instance, and every interaction
element is its own entry. A stage therefore does not extend `WorkbookInteractionElement`; it is an **interaction view**:
a `WorkbookElement` with `interaction: ProgrammingExercise` (the shared exercise) and the grader subset it reports on.

- The controller registers the shared exercise once (found through the stages, deduplicated by instance); all lines of
  its stages bind to that one entry and its one answer Var. Editing in one stage's line or editor shows at once in
  every other stage of the same exercise.
- Sync, persistence, restore and history navigation see only the shared exercise; nothing changes there.

Why not the alternatives:

- *Each stage its own exercise, the next starting from the previous answer*: two states that diverge as soon as the
  learner goes back; against the single-state requirement.
- *Stages as real interactions sharing a serialization key*: two entries under one key would break the instance
  identity `InteractionInfo` relies on, and every reader of histories would have to know which entry is the real one.
- *An "at least these tests" grader per stage*: a grader judges an answer and records its result with it; a stage
  grader would only aggregate other graders' results and be a second place deciding "solved".

### Progress and tasks

- Each placed stage is one task (`WorkbookSection.tasks` yields it like an interaction): its own box number `N.M`,
  its own point in the section menu and path, its own entry for "next open task". The shared exercise is no task.
- A stage's progress is the shared exercise's report restricted to the stage's graders: `InteractionReport.of` gains
  the grader subset it summarises (today always `interaction.gradingElements`). Info strips, submission review and the
  server summary read that report, so they agree on a stage.
- Like every report, it is of the **latest given answer**: if the learner breaks a function of an earlier stage while
  working on a later one, the earlier task turns back to "versucht".
- Every stage is open from the start; stages can be worked on in any order.

### Checking and feedback

- `FeedbackControl` grades a requested subset: `getOrCalculateGrading(forceGrading, forState, graders)`, defaulting to
  `interaction.gradingElements`; `InteractionController.requestGrading(interaction, graders)` passes it through. Results
  are recorded per grader and answer in the one history, so a stage reuses results another stage already recorded for
  the same answer and adds only the missing ones. Tests no placed stage checks never run.
- A stage's check button, feedback and hint read the stage's report. The hint scaffolder is derived per stage:
  `ProgrammingGraders.scaffolderFor` with the stage's graders and its text as `hintTask`.

### Look and editor

- A stage's line is the programming line (`ProgrammingExerciseLine`) with the stage's text, the shared program card and
  the stage's check and hint; it looks like any programming task.
- Edit opens the one editor for the shared exercise (`TaskEditorShell`) **for that stage**: Eva's task panel shows the
  stage's text and the feedback panel only the stage's tests. The stage is part of how the editor was opened, not state
  of the editor.
- `editorConfig` (allowed dependencies, structures, allowed changes, usage limits) and the starting program belong to
  the shared exercise; there are no per-stage editor rules.

## Code locations

| Where | Change |
| --- | --- |
| `workbook/interactions/programming/ProgrammingExerciseStage.scala` (new) | stage element, `graders`, factory, validation |
| `InteractionController`, `InteractionInfo` | register a shared exercise once, bind stages to its entry |
| `WorkbookSection.tasks` | stages as tasks, shared exercises not |
| `InteractionReport.of` | report for a grader subset |
| `FeedbackControl`, `InteractionController.requestGrading` | grade a requested grader subset |
| client: `ProgrammingExerciseLine`, `TaskEditorShell`, Eva task/feedback panels | stage text and stage tests |

## Open design questions

- **Hint at the shared program** in a later stage's line ("Setzt dein Programm aus Aufgabe 3.1 fort"): left out
  until there is a subtle design for it (no obvious design option). Until then the author says in the stage's text that
  it continues the program.

## Decisions

1. No name for stages in the UI: to the learner they are separate tasks (Andre, 21.12.2026).
2. A stage reports the latest answer; an earlier stage broken later shows "versucht" again (Andre, 21.12.2026).
3. All stages are open from the start and can be worked on in any order; the staged descriptions are support, not
   gates (Andre, 21.12.2026).
4. No per-stage editor rules (Andre, 21.12.2026).
5. Each stage is an individual interaction with its own line, so normal content can stand between stages and an author
   may place only some stages of an exercise (Andre, 21.12.2026).
6. No hint at the shared program for now: a stage looks like any task; its text says that it continues the program
   (Andre, 21.12.2026).
