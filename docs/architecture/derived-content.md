# Derived content: sources and views

Content a workbook derives from programs and drawings is one `WorkbookContent`,
[`DerivedContent(label, view)`](../../modules/core/shared/src/main/scala/it/evadid/workbook/elements/WorkbookContent.scala):
a [`ContentView`](../../modules/core/shared/src/main/scala/it/evadid/workbook/elements/ContentView.scala) says
how it is shown, its sources where the data comes from. It stands wherever content does: a content display, a matching
or sorting item, a choice option, a programming exercise's line or Eva's side panel.

| Source | Kinds |
| --- | --- |
| `ProgramSource` | `Fixed(state)`, `Localized(id)` (code from the language map), `OwnAnswer`, `AnswerOf(elementId)` |
| `DrawingSource` | `Fixed(graphic)`, `Localized(id)` (an image or SVG), `TargetOf(elementId, testId)`, `DrawnBy(program)` |
| `WorldSource` | `Fixed(world)`, `StartOf(elementId, testId)`, `TargetOf(elementId, testId)` (a recreate-world grader's worlds), `RunStart(elementId)` (the world that exercise's own runs start in) |
| `StepSource` | `Drawing(program, frame)` (one turtle command per step, framed by a target), `NumberList(program, view)` (one list operation per step, in the view's call), `World(program, start)` (one robot command per step, from a start world) |

| View | Shows |
| --- | --- |
| `Program(source)` | the program in the selected programming language |
| `Drawing(source, mark)` | the drawing; a mark makes one line (`DrawingMark.Line`, find-line) or one step of it (`DrawingMark.Step`) stand out |
| `Comparison(actual, elementId, testId)` | what `actual` leaves against the target of a test (`ProgrammingExercise.targetGrader`), run and judged as that test does: a recreate-shape test's drawing, a recreate-world test's world |
| `Steps(source)` | what the program does, step by step; the steps of an exercise's own start world open at the world left |
| `Console(program)` | the console of an exercise's run, with Run and Stop |
| `Data(program, view)` | the list or sudoku the program leaves |
| `NumberBars(list, operation)` | a number list as bars, the positions an operation read or changed standing out |
| `World(source)` | a robot world |
| `Neighbours(example, k)` | how k-nearest neighbours assigns a new point for one k; the example's points are in the workbook, so it has no source |

Rules:

- **A view only reads.** It never changes an answer, so it can stand anywhere. An editor writes an answer and is no view,
  though it may show views: in find-line, the drawing is a view and choosing a statement is the interaction.
- **References stay in the workbook.** `AnswerOf`, `TargetOf` and `Comparison` name a programming exercise of the same
  workbook. A comparison names one of its recreate-shape or recreate-world tests by test ID and takes its target, how it
  compares (`ShapeComparison`, `RobotWorld.sameAs`) and where it runs the answer (the entry, the start world), so it
  never judges differently from grading; there is one comparison for every test that recreates a target. `TargetOf`
  names a recreate-shape test the same way for a drawing and steps framed by its target. `OwnAnswer` exists only in a
  programming exercise's previews. Marked lines and step frames need a turtle graphic known without running anything
  (`Fixed`, `TargetOf`), a marked step one given as commands (`Fixed`); a console runs an exercise's answer.
  [`ContentReferences`](../../modules/core/shared/src/main/scala/it/evadid/workbook/elements/structure/ContentReferences.scala)
  checks all of this, and a workbook that breaks it fails to load.
- **One resolver, one renderer.** In the client,
  [`DerivedContentView.Sources`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/displayRenderer/DerivedContentView.scala)
  turns sources into signals (answers through `InteractionSignals`, fixed values as `Val`), and `DerivedContentView`
  renders each view from signals only. The caller frames it ([content frame](../lookandfeel/content-frame.md)); cards use
  `ElementCard.derived`.
- **Steps are content.** A program's run becomes a
  [`StepSequence`](../../modules/core/shared/src/main/scala/it/evadid/workbook/elements/StepSequence.scala) in core: at
  each position a `WorkbookContent` (a marked drawing, number bars, a world) and the caption of the step that led there.
  The client's one `StepsView` shows any sequence with the [`StepPlayer`](editor-building-blocks.md#stepplayer); what
  the person can choose about the steps (whether reads count) belongs to the source. Steps show what happened, a test
  says whether it is right. A new kind of steps is a `StepSource` and a `StepSequence`, without a panel of its own.
- **Programming exercises** list their previews as content (`ExercisePreviews`): derived from their graders by default,
  or listed for the line and Eva's side panel.
- **Look** of turtle boards (layers, colours, legend, hover): [turtle drawings](../lookandfeel/turtle-drawings.md).
