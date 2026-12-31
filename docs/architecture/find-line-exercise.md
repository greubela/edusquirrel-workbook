# Find the statement that draws a line

A comprehension task: a turtle drawing is shown with one line highlighted, beside the read-only program that draws it.
The student clicks the statement (a line in Python or Java, a block in Snap) that draws the line (selecting first, with a
mark on mouse-over), then checks.

## Element and configuration

[`FindLineProgrammingExercise`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/findLine/FindLineProgrammingExercise.scala)
(persisted type `FindLineProgrammingExercise`):

| Field | Meaning |
| --- | --- |
| `program: ProgrammingState` | The program, in any language; shown, never changed |
| `lineIndex: Int` | The highlighted line: index into the drawing's pen-down lines in drawing order (`TurtleGraphic.renderLines`, 0-based); an arc's chords count one by one |
| `languages: Seq[ProgrammingLanguage]` | The languages offered as tabs, Snap, Python and Java (default all three); the workbook's language is shown where offered, else the first |

The task text is a `ContentDisplay` before it. Example: the embroidery workbook's functions section (`find-line-roof`).

## Answer and format

`FindLineInteractionFormat` (`Typed[FindLineAnswer, Unit, Unit]`, name `"FindLineInteractionFormat"`). The answer is
`FindLineAnswer(chosen: Option[ChosenStatement])` with `ChosenStatement(language, place)`: in Java and Python the 1-based
line the statement starts on, in Snap the 1-based number of its block in document order (see below), e.g.
`{"chosen":{"language":"Java","place":7}}`. A place names what the student sees, so it is the same kind of key in every
language, and the grader compares it with the place of the statement that drew the line. A choice made in one language is
not shown in another. `validateState` accepts only offered languages. The grader's persisted type is
`"FindLineGrader"`.

## Grading: from a click to the statement that drew the line

[`WrittenStatements`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/findLine/WrittenStatements.scala)
is the one place mapping places to statements, used by the view and the grader alike:

1. The program is written in the language (`convertToLanguage`: one Java or Python module, or a Snap project) and read
   again: a text by `ProgrammingStateConverter.read`, whose `ReadProgram.sourceOrigins` gives each statement's span in
   that text; a Snap project by `readSnap` after [`SnapBlockMarks`](../../modules/core/shared/src/main/scala/it/evadid/vm/state/snap/SnapBlockMarks.scala)
   numbered its command blocks.
2. The written program runs as a `Static` request through the run service (`ExecutionContextInformation.run`,
   cached per page): each turtle command's log entry carries its call site (`ProgramLogEntry.Module.site`, the line or
   block number), and `TurtleGraphic.lineCommands` names, per drawn line, the command that drew it. Together this gives
   each drawn line's statement (`WrittenStatements.drawnBy`); the view shows the drawing once the run ended.
3. A line of a text belongs to the innermost statement covering it (`statementOn`); the answer stores its first line. In
   Snap the innermost block under the pointer is chosen (`SnapBlockRegion.innermostAt`).

**Snap's block numbers.** Snap's reading records no places, and adding them would put Snap blocks into conversion
messages as lines. So `SnapBlockMarks` numbers the command blocks of a
copy of the document (hats and script variables left out) in document order, a block before the blocks in its slots, and
writes each number as the last line of the block's comment. Reading keeps a block's comment lines right before its
statement (`BeSingleLineComment`), so the read tree names each block's statement; a call belongs to the innermost
numbered statement around it. The marks are an ordinary edit of a copy, read by the one Snap reading and never saved:
no new converter and no side channel. For the house example the custom blocks' definitions come first (`square`: 1–3,
`roof`: 4–7), then the green-flag script (8–12).

[`FindLineGrader`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/findLine/FindLineGrader.scala)
runs on request and is correct only for the innermost drawing call (`forward(side)` inside the loop), not for the loop,
the call of the function around it or a turn before it. No choice is incorrect. Because every language is drawn by the
static engine on its `BeExpression`, the drawing and the highlighted line are the same in every language; only the
line numbers differ.

## Renderer and read-only editor

[`HtmlFindLineRenderer`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/interactionRenderer/findLine/HtmlFindLineRenderer.scala)
is an `AnswerView.Card` ([renderer boundary](workbook-interaction-architecture.md#renderer-and-editor-boundary)) with the
drawing as its module. It shows two cards: the drawing (`TurtleDrawingScenes.highlightedLineScene`, the line as `LineResult.Current`) and the
program in [`CodeView`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/eva/CodeView.scala),
Eva's read-only view with its language tabs, which set the workbook's language. `CodeView` passes a `StatementPicking`
per language to its `CodeMirrorEditor`, which shows the code read-only (`Content.Shown`): the pointer's line
(`CodeMirrorHandle.lineAt`) gives the hovered statement, a click writes the answer to the bound answer Var, and hovered
and chosen statements are line decorations (`setStatementMarks`, background only). Check button and feedback come from the shared interaction line.
Its `overview` for reviewers ([look](../lookandfeel/class-overview.md)) uses the same view without choosing, scrolled by
`WorkbookContentPreview.unframedProgram` to `CodeView.chosenMark`; it takes the language of the choice, since another
language does not show it.

The Snap tab shows the marked project in a [`SnapBlockPicker`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/snap/SnapBlockPicker.scala)
instead of the plain preview: `SnapPreviewRenderer.renderBlocks` opens it in a temporary Snap world, as previews do, adds
each custom block's definition under its prototype hat below the scripts (as Snap's block editor shows it), reads each
block's number from its comment, takes the marks off and draws the image with each numbered block's bounds as fractions
of it. The picker marks the hovered and the chosen block with an absolutely placed background over the image, so
nothing moves; no live Snap editor is needed. Like `SnapPreviewEditor`, it keeps the tab's height until its image is
drawn, so the page does not jump.

## Open

- Keyboard selection of statements and blocks; showing, after a wrong check, which lines the chosen statement draws.
- Choices carried across languages (the same tree node in another language's text or blocks).
- Comments inside custom block definitions are not drawn in the Snap tab.
- Several modules, and exercises asking for the call of a function rather than the drawing command.
