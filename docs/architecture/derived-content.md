# Derived content: sources and views

Content a workbook derives from programs and drawings is one `WorkbookContent`,
[`DerivedContent(label, view)`](../../modules/core/shared/src/main/scala/it/evadid/workbook/elements/WorkbookContent.scala):
a [`ContentView`](../../modules/core/shared/src/main/scala/it/evadid/workbook/elements/ContentView.scala) says
how it is shown, its sources where the data comes from. It stands wherever content does: a content display, a matching
or sorting item, a choice option, a programming exercise's line or Eva's side panel.

| Source | Kinds |
| --- | --- |
| `ProgramSource` | `Fixed(state)`, `Localized(id)` (code from the language map), `OwnAnswer`, `AnswerOf(elementId)` |
| `DrawingSource` | `Fixed(graphic)`, `Localized(id)` (an image or SVG), `TargetOf(elementId)`, `DrawnBy(program)` |

| View | Shows |
| --- | --- |
| `Program(source)` | the program in the selected programming language |
| `Drawing(source, markedLine)` | the drawing; a marked line highlights one line (find-line) |
| `Comparison(actual, target)` | what `actual` draws against `target`, judged like `target`'s grader (else stroke by stroke) |
| `Steps(program, frame)` | how the program draws, one command per step |
| `Console(program)` | the console of an exercise's run, with Run and Stop |
| `Data(program, view)` | the list or sudoku the program leaves |

Rules:

- **A view only reads.** It never changes an answer, so it can stand anywhere. An editor writes an answer and is no view,
  though it may show views: in find-line, the drawing is a view and choosing a statement is the interaction.
- **References stay in the workbook.** `AnswerOf` and `TargetOf` name a programming exercise of the same workbook;
  `TargetOf` takes its recreate-shape grader's target and comparison policy, so a comparison never judges differently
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

## Drawing

Decided with Andre on 18 December 2026 (B1):

- **Layers**, from the bottom: grid (axis ticks, while hovered), template, pen-up travel, the drawing, its deviations,
  later steps, the current step, the turtle (`TurtleJsxGraphRenderer.layer`; the current step lies above later steps
  so a later step never hides it). A view's scene decides which layers it shows.
- **Colours** (revised with Andre the same day, colour scheme "B"), as CSS variables in one place (`--turtle-*`,
  `client-components.css`), each with a light and a dark editor variant: the template is a broad pale band; a
  comparison colours its lines by result: correct green, not in the target red, drawn twice orange, and a missing line is
  a thin dashed line in the empty band. The steps draw what is done in the step navigator's colour (the accent), the
  current step and the turtle violet, later steps thin and dashed like missing lines; pen-up travel is pale and dotted.
  Drawings without a comparison or steps stay in the ink colour.
- **Legend** (`TurtleLegend`): centred below the drawing, only for layers the scene shows; two columns for a comparison,
  one for the steps.
- **Angles** come only from turn commands (`TurtleGraphic.renderAngles`): an arc's own turns and a graphic given as lines
  or SVG make none.
- **Hover**: without hover a board shows only its lines. Hovered or focused, and always in an enlarged frame, it adds the
  grid, the axes' numbers and the angles as faint sectors. Only what lies near the pointer (`NearPointerPixels`) is
  labelled: the degrees of angles and the coordinates of the nearest point, given as the axes show them (positive y
  upwards); hovering a line or sector labels its angles too.
