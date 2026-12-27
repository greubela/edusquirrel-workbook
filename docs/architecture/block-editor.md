# Block editor

Eva's **Blocks** tab edits the language-neutral `ProgrammingStateBeExpression` (language `EvaLanguage`) as nested
blocks. [`BlockProgramEditor`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/block/BlockProgramEditor.scala)
works on a `Var[BeProgram]` that the Eva tab binds to the central answer through `ProgrammingStateView`:

```scala
val program = ProgrammingStateView(answer, inactive = BeProgram.empty) {
  case ProgrammingStateBeExpression(expression) => BeProgram(expression)
}(edited => ProgrammingStateBeExpression(edited.fullProgram))
BlockProgramEditor(program, BeBlockLibrary.standard, labels.blocks, humanLanguage)
```

Every edit replaces the program in that Var; other tabs convert from the same `BeExpression` (no Python or regex step
between blocks and drawing).

Looks and interaction: [block editor look and feel](../lookandfeel/block-editor.md).

## Parts

| Part | Responsibility |
| --- | --- |
| **Client** (`editor.code.block`) | `BlockProgramEditor` only composes the drawing signals and these parts |
| `BlockDragging` | Pure hit testing, accepted slots, drop/discard/append decisions (`decide`) |
| `BlockDragController` | The transient `Press`: drags, drop target, slot highlight, value clicks |
| `BlockValueEditor` | Value popup and its draft (Apply disabled while the text is rejected) |
| `BlockLibraryPanel` | Templates, variable blocks, keyboard append, drag previews |
| `BlockVariableDialog` | Completes dropped variable blocks; changes an assignment's variable |
| `BlockViewToolbar`, `BlockWorkspace`, `BlockDrawing` | View options (`BlockView`); mounted drawing and coordinates; laid-out SVG drawings |
| **Core editing** (`vm.editing.tree`) | |
| `BeProgramEditing` | Pure edits addressed by `BeNodePath`: slots, `insert`, `move`, `remove`, `replace`; enforces sequence capacity, required types, no move into itself |
| `BeValueInput` | Parameter, repeat-count and assigned values: typed literals (`true`, `2024-05-01`) or text parsed through `ProgrammingStateConverter`, calls bound to the program's functions, constants folded by `BeProgramInterpreter.foldConstants` (`add(3+5, 3)` → `add(8, 3)`); must fit the expected type, unknown variables rejected |
| `BeBlockLibrary` | Templates parsed from Python, so blocks convert and execute like typed code: `turtle` and `values` (list `items`, for-each, `append`, length); `standard` offers both. New templates join once every writer, Snap's included, has their built-ins |
| `BeFreeScripts` | Free scripts as uncalled `unused_code`, `unused_code_2`, … functions: `detach`, `add`, `tidy` |
| `BeProgramStructure` | Functions/methods of the main sequence, `BeFocus` (main or a function body), known and new variables, type defaults |

## Drawing (core, `vectorShapes.blocks`)

- `BeExpressionBlocks.program` builds an `AppShapeElement` tree of laid-out outlines and text with a control-flow
  overlay (`FlowLayout`); elements carry a `BlockRole` for hit testing. Highlights only recolour, so nothing moves during
  a drag.
- `BlockView` chooses slot display (a bar over the destination gap while dragging, as in Snap!, by default; always or
  never placeholder rows) and whether control flow is drawn (hidden: Snap!-like C-blocks, used by library templates and
  drag previews).
- Shapes match the reference drawings in `legacy-block-drawings.json` (`BlockShapeFixtureSpec`).

### Flowchart gutter

`CodeMirrorFlowchartGutter` (shown by default) draws the same `FlowLayout` with row heights from CodeMirror's measured
lines (`CodeMirrorFlowchartRendering`): rows sharing a line split its height, a structure's closing row lies on its last
line, and lines grow to `Flowchart.minLineHeights`. After a `return` the path is hidden; `else if` chains keep three
columns (green after a true condition, red after a false one, yellow while inactive). CodeMirror line heights are whole
pixels (`round()` in `editors.css`, `structure-editor.css`), since fractional heights left equal lines 23 or 24 px
apart.

The reader's one setting (`FractionalCodeEditorConfig.showFlowchartGutter`, in the workbook the user's
`HomepageControl.structureEditorConfig`, as `HomepageSignalInfo.flowchartShown`) decides it for every CodeMirror view:
editors take it as the `flowchart` signal of `CodeMirrorEditor.Content.Edited`, read-only views (code previews, the
debugger) in `Content.Shown`; no editor configuration holds a copy of it. Snap! previews are Snap's own images and have no gutter.
