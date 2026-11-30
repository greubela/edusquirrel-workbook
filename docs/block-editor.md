# Block editor

Eva's **Blocks** tab edits the language-neutral expression representation
(`ProgrammingStateBeExpression`, language `EvaLanguage`) as nested blocks.
Its editor, [`BlockProgramEditor`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/BlockEditor/BlockProgramEditor.scala),
works on a `Var[BeProgram]`; its Eva tab binds it to the central answer through
`ProgrammingStateView`:

```scala
val program = ProgrammingStateView(answer, inactive = BeProgram.empty) {
  case ProgrammingStateBeExpression(expression) => BeProgram(expression)
}(edited => ProgrammingStateBeExpression(edited.fullProgram))
BlockProgramEditor(program, BeBlockLibrary.turtle, labels.blocks, humanLanguage)
```

Every edit replaces the program in that Var. Other tabs convert from the same
`BeExpression`; there is no Python or regex step between the blocks and the drawing.

## Client parts (`editor.code.BlockEditor`)

`BlockProgramEditor` only composes the drawing signals and these parts:

| Part | Responsibility |
| --- | --- |
| `BlockDragging` | Pure hit testing, accepted slots, drop/discard/append decisions. |
| `BlockDragController` | The transient `Press`: drags, drop target, slot highlight, value clicks. |
| `BlockValueEditor` | The value popup and its draft. |
| `BlockLibraryPanel` | Templates, keyboard append and drag previews. |
| `BlockViewToolbar` | View options (`BlockView`). |
| `BlockWorkspace` | The mounted drawing and client/drawing/workspace coordinates. |
| `BlockDrawing` | Laid-out drawings and their decorated SVG images. |

## Editing (core, `vm.editing`)

| Type | Responsibility |
| --- | --- |
| `BeProgramEditing` | Pure edits addressed by `BeNodePath` (child roles from the root): slots, `insert`, `move`, `remove`, `replace`. Slots enforce sequence capacity and required types; a statement cannot move into itself. |
| `BeValueInput` | Parameter, repeat-count and assigned values. Typed positions accept literals (`true`, `2024-05-01`); otherwise the text is parsed with `SourceParsing`, calls are bound to the program's own functions, and `BeProgramInterpreter.foldConstants` computes operators on literals (`3+5` → `8`, `add(3+5, 3)` → `add(8, 3)`). The result must fit the expected type; unknown variables are rejected. |
| `BeBlockLibrary` | Templates parsed from Python, so inserted blocks convert and execute like typed code. |

## Drawing (core, `vectorShapes.blocks`)

`BeExpressionBlocks.program` builds an `AppShapeElement` tree from the expression:
`BlockArrangement`s (around-child, rows, columns, sequence rows, fixed) lay out
`BlockPaths` outlines and centered text; `FlowLayout` draws the control-flow
overlay (`FlowShape` per row, nested via a stack). Elements carry a typed
`BlockRole` (`Statement`, `Slot`, `Value`) that the client uses for hit testing.
`BlockHighlight` recolours slots while dragging; layout does not depend on it.
The CodeMirror flowchart gutter (`CodeMirrorFlowchartGutter`) uses the same `FlowLayout`
with its connector backgrounds (`FlowLayout.backgrounds`). Its row heights come from
CodeMirror's measured line heights instead of expressions: rows sharing a line split
its height, closing rows move onto following lines without rows (such as `}`), a start
sharing its line moves up onto a free line (or the header line CodeMirror shows above the
first line while the chart uses it), and the segment size is the largest (up to 3 px) at
which the most crowded line still fits. The gutter is shown by default.

The drawings reproduce the former legacy block shapes: geometry, text positions
and colours are pinned by `BlockShapeFixtureSpec` against recorded legacy output
(`modules/client/src/test/resources/blocks/legacy-block-drawings.json`). Blocks are
drawn one control-flow segment below the overlay origin so that both align.

## Interaction

Templates are dragged from the library into the nearest accepting slot (pointer
events, so touch works too); program statements move between slots or are removed
by dropping them on the library. Enter or Space on a focused template appends it.
Clicking a value opens a popup whose Apply is disabled while the text is rejected.

Tests: `BeProgramEditingSpec`, `BeExpressionBlocksSpec` (shared core),
`BlockProgramEditorSpec`, `BlockShapeFixtureSpec` (client, jsdom) and
`tools/dev/block-editor.browser.test.mjs` (Chromium).
