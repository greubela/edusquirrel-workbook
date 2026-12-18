# Derived content: sources and views

Content a workbook derives from programs and drawings is one `WorkbookContent`,
[`DerivedContent(label, view)`](../modules/core/shared/src/main/scala/it/evadid/core/datastructures/language/WorkbookContent.scala):
a [`ContentView`](../modules/core/shared/src/main/scala/it/evadid/core/datastructures/language/ContentView.scala) says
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
  [`ContentReferences`](../modules/core/shared/src/main/scala/it/evadid/workbook/elements/structure/ContentReferences.scala)
  checks all of this, and a workbook that breaks it fails to load.
- **One resolver, one renderer.** In the client,
  [`DerivedContentView.Sources`](../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/displayRenderer/DerivedContentView.scala)
  turns sources into signals (answers through `InteractionSignals`, fixed values as `Val`), and `DerivedContentView`
  renders each view from signals only. The caller frames it ([content frame](content-frame.md)); cards use
  `ElementCard.derived`.
- **Programming exercises** list their previews as content (`ExercisePreviews`): derived from their graders by default,
  or listed for the line and Eva's side panel.

## Drawing

Decided with Andre on 18 December 2026 (B1, scheme B, "dark is yours"):

- **Layers**, from the bottom: grid (axis ticks, while hovered), template, pen-up travel, the drawing, its deviations,
  later steps, the current step, the turtle (`TurtleJsxGraphRenderer.layer`; the current step lies above later steps
  so a later step never hides it). A view's scene decides which layers it shows.
- **Colours**, as CSS variables in one place (`--turtle-*`, `client-components.css`): the template is a broad light grey
  band; the own drawing is dark everywhere; too much is red, drawn twice orange; a missing line is the empty band; the
  current step has the accent colour, later steps are very pale; pen-up travel is very light grey and dotted. Green
  marks only the overall result, never a line. On a dark editor surface the drawing is the light ink, so the template
  band, later steps and pen-up travel are mixed from the ink into the surface instead of light grey.
- **Legend** (`TurtleLegend`): centred below the drawing, only for layers the scene shows; two columns for a comparison,
  one for the steps.
- **Angles** come only from turn commands (`TurtleGraphic.renderAngles`): an arc's own turns and a graphic given as lines
  or SVG make none. They show while the board is hovered and always in an enlarged frame.
