# Find the statement that draws a line

A comprehension task: a turtle drawing is shown with one line highlighted, beside the read-only program that draws it.
The student clicks the statement that draws the line (selecting first, with a mark on mouse-over), then checks.

## Element and configuration

[`FindLineProgrammingExercise`](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/findLine/FindLineProgrammingExercise.scala)
(persisted type `FindLineProgrammingExercise`):

| Field | Meaning |
| --- | --- |
| `program: ProgrammingState` | The program, in any language; shown, never changed |
| `lineIndex: Int` | The highlighted line: index into the drawing's pen-down lines in drawing order (`TurtleGraphic.renderLines`, 0-based); an arc's chords count one by one |
| `languages: Seq[ProgrammingLanguage]` | The languages offered as tabs, Python and Java (default both); the workbook's language is shown where offered, else the first |

The task text is a `ContentDisplay` before it. Example: the test workbook's first section (`find-line-roof`).

## Answer and format

`FindLineInteractionFormat` (`Typed[FindLineAnswer, Unit, Unit]`, name `"FindLineInteractionFormat"`). The answer is
`FindLineAnswer(chosen: Option[ChosenStatement])` with `ChosenStatement(language, line)`: the statement starting on that
1-based line of the program as written in that language, e.g. `{"chosen":{"language":"Java","line":7}}`. A choice made in
one language is not shown in another. `validateState` accepts only offered languages. The grader's persisted type is
`"FindLineGrader"`.

## Grading: from a click to the statement that drew the line

[`WrittenStatements`](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/findLine/WrittenStatements.scala)
is the one place mapping lines to statements, used by the view and the grader alike:

1. The program is written in the language (`convertToLanguage`, one module) and read again
   (`ProgrammingStateConverter.read`), whose `ReadProgram.sourceOrigins` gives each statement's span in that text.
2. The tree read is run (`BeProgramInterpreter`). `ProgramExecution.turtleCalls` names, per turtle command, the call node
   that issued it; `TurtleGraphic.lineCommands` names, per drawn line, the command that drew it. Together with
   `sourceOrigins` this gives each drawn line's statement (`drawing(index)`).
3. A line of the text belongs to the innermost statement covering it (`statementOn`); the answer stores its first line.

[`FindLineGrader`](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/findLine/FindLineGrader.scala)
runs on request and is correct only for the innermost drawing call (`forward(side)` inside the loop), not for the loop,
the call of the function around it or a turn before it. No choice is incorrect. Because every language is drawn by the
same `BeExpression` interpreter, the drawing and the highlighted line are the same in every language; only the line
numbers differ.

## Renderer and read-only editor

[`HtmlFindLineRenderer`](../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/interactionRenderer/findLine/HtmlFindLineRenderer.scala)
shows two cards: the drawing (`TurtleDrawingGrading.highlightedLineScene`, the line as `LineResult.Current`) and the
program in [`CodeView`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/EvaEditor/CodeView.scala),
Eva's read-only view with its language tabs, which set the workbook's language. `CodeView` passes a `StatementPicking`
per language to `CodeMirrorDisplay`: the pointer's line (`CodeMirrorHandle.lineAt`) gives the hovered statement, a click
writes the answer to the bound answer Var, and hovered and chosen statements are line decorations
(`setStatementMarks`, background only). Check button and feedback come from the shared interaction line.

## Out of scope (follow-ups)

- **Snap blocks.** Snap's reading records no source places, and the block preview is an image; clicking a block needs
  block bounds from the preview and a block → statement mapping. Until then `languages` accepts Python and Java only.
- Keyboard selection of statements; showing, after a wrong check, which lines the chosen statement draws.
- Choices carried across languages (the same tree node in another language's text).
- Several modules, and exercises asking for the call of a function rather than the drawing command.
