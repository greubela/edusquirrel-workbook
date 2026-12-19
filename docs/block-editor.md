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
- **Snap**: Snap!'s shapes 1:1 ([`SnapBlockPaths`](../modules/core/shared/src/main/scala/it/evadid/core/datastructures/vectorShapes/blocks/SnapBlockPaths.scala)
  follows Snap's `blocks.js`, scaled by font size), every script statement a command, category colours, a green-flag hat
  on `main`, no control-flow drawing or placeholder rows (`BlockView.in`). The library groups blocks behind Snap's
  category buttons, by [`SnapPalette`](../modules/core/shared/src/main/scala/it/evadid/vm/state/snap/SnapPalette.scala)
  as the native editor's grouped palette does. Labels stay Eva's: deliberately, only the shapes follow Snap.

Both looks edit through the same roles (slots, statements, values, variables).

## Drawing (core, `vectorShapes.blocks`)

- `BeExpressionBlocks.program` builds an `AppShapeElement` tree of laid-out outlines and text with a control-flow
  overlay (`FlowLayout`); elements carry a `BlockRole` for hit testing. Highlights only recolour, so nothing moves during
  a drag.
- `BlockView` chooses slot display (a bar over the destination gap while dragging, as in Snap!, by default; always or
  never placeholder rows) and whether control flow is drawn (hidden: Snap!-like C-blocks, used by library templates and
  drag previews).
- Shapes reproduce the former legacy drawings (`BlockShapeFixtureSpec`, `legacy-block-drawings.json`).

### Flowchart gutter

`CodeMirrorFlowchartGutter` (shown by default) draws the same `FlowLayout` with row heights from CodeMirror's measured
lines (`CodeMirrorFlowchartRendering`): rows sharing a line split its height, a structure's closing row lies on its last
line, and lines grow to `Flowchart.minLineHeights`. After a `return` the path is hidden; `else if` chains keep three
columns (green after a true condition, red after a false one, yellow while inactive). CodeMirror line heights are whole
pixels (`round()` in `editors.css`, `structure-editor.css`), since fractional heights left equal lines 23 or 24 px
apart.

The reader's one setting (`FractionalCodeEditorConfig.showFlowchartGutter`, in the workbook the user's
`HomepageControl.structureEditorConfig`) decides it for every CodeMirror view: editors take it in
`CodeMirrorEditor.Content.Edited`'s configuration, read-only views (code previews, the debugger) in
`Content.Shown`; neither has a default. Snap! previews are Snap's own images and have no gutter.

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
