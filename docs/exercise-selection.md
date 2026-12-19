# Exercise selection: "solve at least X of Y"

Status: design agreed with Andre on 19.12.2026 and implemented. Proposed on 19.12.2026 in the project thread "Sammel-Interaktion „X von Y“ entwerfen"
(sketch `sammel-interaktion/skizze1-galerie.png` in the project files).

## Goal

A task that offers Y exercises and is solved once the learner has solved at least X of them, for example "draw 3 of
these 10 turtle shapes", and, with X = 0, an optional deepening ("Vertiefung") to keep practising.

## Proposal

### Model: a structure element, not an interaction

[`ExerciseSelection(elementId, title, required, choices)`](../modules/core/shared/src/main/scala/it/evadid/workbook/elements/structure/ExerciseSelection.scala),
a `WorkbookStructureElement` beside `ExerciseContainer` (persisted type `ExerciseSelection`); each `Choice` is a
programming exercise with the title its card shows.

It has **no answer and no history of its own**. Its state is derived from its exercises' reports, exactly like a task's
progress today (`InteractionProgress.ofTask`):

- `InteractionProgress.of(task, progresses)` decides every task's progress; for a selection `ofSelection(required, progresses)`: correct once at least `required` exercises
  are correct (`CorrectByAi` if one of the counted ones is only that and fewer than `required` are `Correct`),
  interacted once any is answered, else not interacted.
- A selection is one task (`WorkbookSection.tasks`): one point in the section menu and path, one box number `N.M`
  (`Workbook.taskNumbers`). An optional one is not among `WorkbookSection.requiredTasks`, which decide whether the
  section graph shows a section as finished.

Why not an interaction with an "at least X" grader: a grader judges the exact answer it is given and records its result
with that answer. A selection has no answer; a grader reading other interactions' histories would change its verdict
without any answer of its own changing, would need its own fake format and history, and would be a second place
deciding "solved" beside the exercises' own graders (rule: one place per rule).

### The exercises belong to the selection

The selection holds its exercises as children (like a container), it does not link to exercises elsewhere. Each
exercise then appears once in the workbook, counts once, and keeps its own answer and history unchanged (no new
persisted data). References to exercises in other places would show an exercise twice and count it in two tasks.

### Look (sketch 1)

- The box shows title and text, then a **goal line**: "Löse mindestens X von Y", X rings that fill green with each
  solved exercise, and "n von X geschafft". Reached: the line turns green, "geschafft – weitere sind freiwillig".
- Below, the exercises as a **gallery of cards**: each card shows the exercise's first preview (for a turtle exercise
  its target drawing, `ExercisePreviews`), its title and its status (solved: green frame and tick; tried: "versucht";
  open: plain). Hover changes only the background.
- A click on a card opens the exercise's editor directly (`TaskEditorShell`, as its Edit button does). Closing returns
  to the gallery.
- With X = 0 the box is an optional deepening: goal line "Freiwillig · übe weiter, so viel du magst", the box's
  interaction bar dashed; its point in menu and path is dashed and it never counts as open.

### Navigation and reports

- "Next open task" (`WorkbookJumpRail`) skips the remaining exercises of a selection once it is fulfilled, and always
  those of an optional one. Previous/next step through the cards.
- "Next open task" reads `ExerciseSelection.needsMore`; `WorkbookSection.selectionOf` finds an exercise's selection.

To do: the submission review still lists the exercises one by one; it should report the selection ("3 of 10 solved, 3
required") once a review scheme needs it.

### Validation (`ContentReferences`-style, at load)

At least one exercise, `0 <= required <= choices.size`, and every exercise opens in Eva (a programming exercise that is
not read-only); a workbook breaking this fails to load. Other exercises are left out rather than shown in a gallery that
does not fit them. A card previews the exercise's target shape, else its first overview preview (`Choice.preview`).

## Decisions

1. A structure element holding its own exercises, not an interaction with an "at least X of Y" grader and not links
   to exercises elsewhere (Andre, 19.12.2026).
2. An optional deepening is a selection with X = 0, no separate "optional" flag (Andre, 19.12.2026).
3. Only exercises that open in an editor may be members; others are rejected at load (Andre, 19.12.2026).
4. Each card shows the exercise's own title (Andre, 19.12.2026).
