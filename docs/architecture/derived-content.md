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
| `WorldSource` | `StartOf(elementId, testId)`, `TargetOf(elementId, testId)` (a recreate-world grader's worlds), `LeftBy(program, elementId)` (what a program leaves of the world that exercise's own runs start in) |

| View | Shows |
| --- | --- |
| `Program(source)` | the program in the selected programming language |
| `Drawing(source, markedLine)` | the drawing; a marked line highlights one line (find-line) |
| `Comparison(actual, target)` | what `actual` draws against `target`, judged like `target`'s grader (else stroke by stroke) |
| `Steps(program, frame)` | how the program draws, one command per step |
| `Console(program)` | the console of an exercise's run, with Run and Stop |
| `Data(program, view)` | the list or sudoku the program leaves |
| `DataSteps(program, view)` | how the program changes the number list of the view's call, one list operation per step |
| `World(source)` | a robot world; one left by a program is computed from a run and drawn once, like a drawing |
| `WorldSteps(program, start)` | how the program changes the start world, one robot command per step, ending with its grader's verdict |
| `Neighbours(example, k)` | how k-nearest neighbours assigns a new point for one k; the example's points are in the workbook, so it has no source |

Rules:

- **A view only reads.** It never changes an answer, so it can stand anywhere. An editor writes an answer and is no view,
  though it may show views: in find-line, the drawing is a view and choosing a statement is the interaction.
- **References stay in the workbook.** `AnswerOf` and `TargetOf` name a programming exercise of the same workbook;
  `TargetOf` names one of its recreate-shape graders by test ID and takes its target, comparison (`ShapeComparison`) and entry, so a
  comparison (and steps framed by the target) runs the answer from the grader's entry and never judges differently
  from grading. `OwnAnswer` exists only in a programming exercise's previews. Comparisons, marked lines and step frames
  need a turtle graphic known without running anything (`Fixed`, `TargetOf`); a console runs an exercise's answer.
  [`ContentReferences`](../../modules/core/shared/src/main/scala/it/evadid/workbook/elements/structure/ContentReferences.scala)
  checks all of this, and a workbook that breaks it fails to load.
- **One resolver, one renderer.** In the client,
  [`DerivedContentView.Sources`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/displayRenderer/DerivedContentView.scala)
  turns sources into signals (answers through `InteractionSignals`, fixed values as `Val`), and `DerivedContentView`
  renders each view from signals only. The caller frames it ([content frame](../lookandfeel/content-frame.md)); cards use
  `ElementCard.derived`.
- **Programming exercises** list their previews as content (`ExercisePreviews`): derived from their graders by default,
  or listed for the line and Eva's side panel.
- **Look** of turtle boards (layers, colours, legend, hover): [turtle drawings](../lookandfeel/turtle-drawings.md).
