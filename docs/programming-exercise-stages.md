# Programming exercise stages: one program, several tasks

Status: **design, not agreed**. Proposed on 21.12.2026 in the project thread "Zwischenschritte in Programmier-Aufgaben
entwerfen". Nothing of it is implemented.

## Goal

A programming exercise that is worked on in stages: stage 1 describes two functions and is solved once the two unit
tests for them pass; stage 2 continues **the same program** with a new description for a new function and is solved
once its tests (and those of stage 1) pass; and so on. The learner writes one program throughout: there is a single
answer state, never a copy handed from one stage to the next.

Related: the [exercise selection](exercise-selection.md) ("solve at least X of Y") also derives a task's progress from
what its exercises report instead of having an answer of its own. Stages do the same, but for one exercise viewed
several times rather than several exercises.

## Proposal

### Model: a structure element around one exercise

`ProgrammingStages(elementId, exercise: ProgrammingExercise, stages: Seq[Stage])`, a `WorkbookStructureElement` beside
`ExerciseSelection` (persisted type literal `ProgrammingStages`, structuring type `PROGRAMMING_STAGES`), in
`workbook/elements/structure/`.

```scala
final case class Stage(stageId: String, title: LanguageMapContentId, instructionText: LanguageMapContentId,
    introducedTests: Seq[String]) // test IDs of the exercise's ProgrammingUnitTestGraders
```

- The **exercise** is a normal `ProgrammingExercise`: its `initProgram`, `editorConfig` and *all* tests of all stages
  (`graders.availableGraders`). It owns the one answer, the one history and the one persisted format
  (`TurtleRecreateShapeInteractionFormat`, unchanged). No new persisted history data.
- A **stage** has no answer, no history and no graders of its own. It is a view of the exercise: its title, its own
  task text, and the tests it introduces.
- `ProgrammingStages.gradersOf(stage)` is the one place deciding what a stage checks: the tests introduced by this and
  all earlier stages (cumulative, so stage 2 does not count as solved while it breaks stage 1) plus the exercise's
  always-on graders (permissions, protected functions, usage limits). Tests of later stages are never run, shown or
  counted in an earlier stage: they would fail for functions the learner has not been asked for yet.
- Validation at load: at least one stage, stage IDs unique, every `introducedTests` ID names a test of the exercise,
  every test belongs to exactly one stage, the exercise is not read-only and has no `instructionText` of its own (the
  stages carry the text; one place per text).

Why not the alternatives:

- *Two exercises, the second starting from the first's answer*: two states that diverge as soon as the learner goes
  back to stage 1; violates the single-state requirement.
- *Stage elements referencing an exercise placed elsewhere*: the exercise would need a home of its own where it is not a
  task, and references could show it twice (the same reason the selection holds its exercises as children).
- *One exercise with an "at least these tests" grader per stage*: a grader judges the answer and records its result
  with it; a stage grader would only aggregate other graders' results and be a second place deciding "solved".

### Progress and tasks

- Each stage is one task (`WorkbookSection.tasks` yields the stages of a `ProgrammingStages`, not the exercise): its own
  box number `N.M`, its own point in the section menu and path, its own entry for "next open task".
- A stage's progress is the exercise's report restricted to `gradersOf(stage)`: `InteractionReport.of` gains the grader
  subset it summarises (today it always takes `interaction.gradingElements`), and `InteractionProgress.of` gets the
  stage's report like any other interaction's. Everything that reads reports (info strips, submission review, server
  summary) then agrees on a stage's state.
- Like every report, this is of the **latest given answer**: if the learner breaks a stage-1 function while working on
  stage 2, stage 1 turns back to "versucht". This is honest and needs no second rule (see open decision 2).

### Checking and feedback

- `FeedbackControl` grades a requested subset: `getOrCalculateGrading(forceGrading, forState, graders)`, defaulting to
  `interaction.gradingElements`; `InteractionController.requestGrading(interaction, graders)` passes it through. Results
  are recorded per grader and answer in the one history as today, so checking stage 2 reuses stage-1 results already
  recorded for the same answer and adds the new ones.
- Feedback panels, the check button state (`gradingRequestable`) and the hint read the stage's report. The hint
  scaffolder is derived per stage: `ProgrammingGraders.scaffolderFor` with the stage's graders and the stage's text as
  `hintTask`.

### Look and editor

- In the workbook each stage is a normal programming box: the stage's title and text, then the shared program card
  (the same answer in every stage's box), with check/hint for that stage. Later boxes show "Baut auf Schritt N.M auf".
- Clicking Edit in a stage opens the one editor for the exercise (`TaskEditorShell`) **in that stage**: Eva's task panel
  shows the stage's text, earlier stages' texts collapsed above it, and the feedback panel only that stage's tests. The
  stage is part of how the editor was opened (like its target interaction), not state of the editor.
- No locking: stage 2 can be opened before stage 1 is solved (see open decision 3).

### What stays per exercise

`editorConfig` (allowed dependencies, structures, allowed changes, usage limits) and the starting program stay per
exercise for now. Per-stage editor rules (for example "stage 1 may only change `f` and `g`") would make the
permission check depend on the stage; left out until an exercise needs it (see open decision 4).

## Code locations

| Where | Change |
| --- | --- |
| `workbook/elements/structure/ProgrammingStages.scala` (new) | element, `Stage`, `gradersOf`, factory, validation |
| `WorkbookStructuringType` | `PROGRAMMING_STAGES` |
| `WorkbookSection.tasks`, `stagesOf` | stages as tasks; the stages element of an exercise |
| `InteractionReport.of`, `InteractionProgress.of` | report and progress for a grader subset |
| `FeedbackControl`, `InteractionController.requestGrading` | grade a requested grader subset |
| client: programming box renderer, `TaskEditorShell`, Eva task/feedback panels | stage text and stage tests |
| `WorkbookJumpRail` | next open task steps through stages |

## Open decisions

1. **Name**: "Schritte" / "Etappen" / "Stufen" in the UI; `ProgrammingStages` in code.
2. **Progress after a regression**: a stage reports the latest answer (proposed), or "once solved stays solved" (would
   need reports of earlier answers, against the rule that a report is of the given answer only).
3. **Opening later stages**: always open (proposed), or locked until the earlier stage is solved.
4. **Per-stage editor rules** (allowed changes, new commands per stage): left out (proposed), or a stage-level
   `ProgrammingEditorConfig` override.
5. **Content between stages**: stages are consecutive boxes in one structure element (proposed). If text or other
   tasks must sit between two stages, the stages would have to become elements placed in the section that refer to
   their `ProgrammingStages` by ID.

## Decisions

None yet.
