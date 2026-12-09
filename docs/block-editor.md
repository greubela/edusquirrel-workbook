# Block editor

Eva's **Blocks** tab edits the language-neutral `ProgrammingStateBeExpression` (language `EvaLanguage`) as nested
blocks. [`BlockProgramEditor`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/BlockEditor/BlockProgramEditor.scala)
works on a `Var[BeProgram]` that the Eva tab binds to the central answer through `ProgrammingStateView`:

```scala
val program = ProgrammingStateView(answer, inactive = BeProgram.empty) {
  case ProgrammingStateBeExpression(expression) => BeProgram(expression)
}(edited => ProgrammingStateBeExpression(edited.fullProgram))
BlockProgramEditor(program, BeBlockLibrary.standard, labels.blocks, humanLanguage)
```

Every edit replaces the program in that Var; other tabs convert from the same `BeExpression` (no Python or regex step
between blocks and drawing).

## Parts

| Part | Responsibility |
| --- | --- |
| **Client** (`editor.code.BlockEditor`) | `BlockProgramEditor` only composes the drawing signals and these parts |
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

## Looks

`BlockRenderingConfig.look` chooses how blocks look; the toolbar switches it:

- **Eva** (default): shapes per data type, with the control-flow options of `BlockView` and the flowchart.
- **Snap**: Snap!'s shapes 1:1: [`SnapBlockPaths`](../modules/core/shared/src/main/scala/it/evadid/core/datastructures/vectorShapes/blocks/SnapBlockPaths.scala)
  follows the outlines and paddings of Snap's `blocks.js` (commands and hats whose notches and bumps interlock,
  reporters, predicates, C-slots, input slots), scaled by the font size over Snap's 10px. Every statement of a script
  is a command, whatever it returns. Category colours, a green-flag hat on `main`, no control-flow drawing or
  placeholder rows (`BlockView.in`). The
  library offers its blocks by category behind Snap's category buttons. Categories, their order and colours come from
  [`SnapPalette`](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/state/snap/SnapPalette.scala),
  which the native Snap editor's grouped palette uses too. Labels are those of Eva's look, not Snap's block texts
  (a deliberate choice: only the shapes follow Snap).

Both looks edit through the same roles (slots, statements, values, variables).

## Drawing (core, `vectorShapes.blocks`)

- `BeExpressionBlocks.program` builds an `AppShapeElement` tree: `BlockArrangement`s lay out `BlockPaths` outlines and
  text; `FlowLayout` draws the control-flow overlay (`FlowShape` per row). Elements carry a `BlockRole` (`Statement`,
  `Slot`, `Value`, `Target`) for hit testing. `BlockHighlight` only recolours, so nothing moves during a drag.
- `BlockView`: `SlotDisplay.OnDrop` (default, as in Snap!) draws a bar over the destination gap while dragging,
  `Always` shows placeholder rows, `Hidden` none. `ControlFlowDisplay.Hidden` draws Snap!-like C-blocks; library
  templates and drag previews use it.
- Shapes reproduce the former legacy drawings, pinned by `BlockShapeFixtureSpec` against
  `modules/client/src/test/resources/blocks/legacy-block-drawings.json`.

### Flowchart gutter

`CodeMirrorFlowchartGutter` (shown by default) reuses `FlowLayout` and its connector backgrounds with row heights from
CodeMirror's measured lines:

- Rows sharing a line split its height; a structure's closing row lies on its last line (`FlowStatement.endLine`), a
  start sharing its line moves up onto a free line. Line heights grow to `Flowchart.minLineHeights`
  (`CodeMirrorFlowchartRendering`). Segments are 6 px; flow lines a third (`BlockRenderingConfig.flowStrokeFraction`).
- A `return` (`FlowShape.Return`) ends the method; the path after it is `FlowStroke.Hidden`.
- `else if` chains keep three columns (`FlowLine.Regroup`) via `ElseIfSplit`, `ElseIfResplit` and `ElseIfUnion`.
  Green paths follow a true condition, red a false one, yellow ones are inactive until a union.
- CodeMirror line heights are whole pixels (`round()` in `editors.css` and `JavaFunctionEditor.css`), with or without
  the gutter: text is drawn at whole pixels, so fractional heights (1.65 × 14 px = 23.1 px) left equal lines 23 or 24 px
  apart.

## Interaction

- One body at a time (`BeFocus`): `main` or the function chosen above the workspace, with its free scripts beside it.
  Definitions are not drawn; classes and functions are added through the class diagrams of the parsed languages.
- **new variable** asks for name and type and assigns the type's default; **set variable** and clicking an
  assignment's variable choose among the body's known variables.
- Templates drag (pointer events, so touch works) into the nearest accepting slot; Enter/Space appends a focused one;
  dropping a statement on the library removes it.
- A drop inserts at the nearest accepted slot within `detachReach` px (default 100); farther away it detaches the
  statement into a **free script**, as Snap! scripts without a hat convert, so every language keeps them. Free scripts
  stack right of the program, have no stored positions and are tidied after each drop.

Tests: `BeProgramEditingSpec`, `BeExpressionBlocksSpec` (core), `BlockProgramEditorSpec`, `BlockShapeFixtureSpec`
(client, jsdom), `tools/dev/block-editor.browser.test.mjs` (Chromium).
