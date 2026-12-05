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
BlockProgramEditor(program, BeBlockLibrary.standard, labels.blocks, humanLanguage)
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
| `BlockLibraryPanel` | Templates, the variable blocks, keyboard append and drag previews. |
| `BlockVariableDialog` | Completes dropped variable blocks and changes an assignment's variable. |
| `BlockViewToolbar` | View options (`BlockView`). |
| `BlockWorkspace` | The mounted drawing and client/drawing/workspace coordinates. |
| `BlockDrawing` | Laid-out drawings and their decorated SVG images. |

## Editing (core, `vm.editing.tree`)

| Type | Responsibility |
| --- | --- |
| `BeProgramEditing` | Pure edits addressed by `BeNodePath` (child roles from the root): slots, `insert`, `move`, `remove`, `replace`. Slots enforce sequence capacity and required types; a statement cannot move into itself. |
| `BeValueInput` | Parameter, repeat-count and assigned values. Typed positions accept literals (`true`, `2024-05-01`); otherwise the text is parsed through `ProgrammingStateConverter`, calls are bound to the program's own functions, and `BeProgramInterpreter.foldConstants` computes operators on literals (`3+5` → `8`, `add(3+5, 3)` → `add(8, 3)`). The result must fit the expected type; unknown variables are rejected. |
| `BeBlockLibrary` | Templates parsed from Python, so inserted blocks convert and execute like typed code: `turtle` (motion, pen, loops, branches) and `values` (a list `items` with for-each, `append` and its length, shown printed). The Eva tab offers `standard`, both. Further templates join once every writer, Snap's included, has their built-ins. |
| `BeFreeScripts` | Free scripts as `unused_code` functions: `detach`, `add`, `tidy` (drop empty ones, renumber). |
| `BeProgramStructure` | Functions and methods of the main sequence; `BeFocus` (main or a function body); known variables; new variables; type defaults (`0`, `0.0`, `False`, `""`). |

## Drawing (core, `vectorShapes.blocks`)

`BeExpressionBlocks.program` builds an `AppShapeElement` tree from the expression:
`BlockArrangement`s (around-child, rows, columns, sequence rows, fixed) lay out
`BlockPaths` outlines and centered text; `FlowLayout` draws the control-flow
overlay (`FlowShape` per row, nested via a stack). Elements carry a typed
`BlockRole` (`Statement`, `Slot`, `Value`) that the client uses for hit testing.
`BlockHighlight` recolours blocks while dragging; layout does not depend on it, so
no block moves during a drag.

`BlockView` selects the drawing: `SlotDisplay.OnDrop` (default, as in Snap!) lays
slots out as invisible zero-height gaps and draws a thin bar over the destination
gap while dragging; `Always` draws every slot as a placeholder row ("Show
placeholders"); `Hidden` has no slots (library). `ControlFlowDisplay.Hidden` stacks
statements and draws `if`/`else`, `repeat … times` and `repeat while` as Snap!-like
C-blocks around their bodies; library templates and drag previews use this view,
so they look like the block that is inserted.
The CodeMirror flowchart gutter (`CodeMirrorFlowchartGutter`) uses the same `FlowLayout`
with its connector backgrounds (`FlowLayout.backgrounds`). Its row heights come from
CodeMirror's measured line heights instead of expressions: rows sharing a line split
its height (a statement among them keeps the three segments its arrow needs), a structure's closing row lies on its last line (`FlowStatement.endLine`: Java's closing brace, Python's last statement), other closing rows
move onto following lines without rows, a start
sharing its line moves up onto a free line (or the header line CodeMirror shows above the
first line while the chart uses it). The segment size is fixed at 6 px and flow lines are a
third of it (2 px) wide (`BlockRenderingConfig.flowStrokeFraction`), symbol outlines a sixth (1 px); each line is as high as the larger of its text and its rows' minimum heights
(`Flowchart.minLineHeights`, applied as line decorations by `CodeMirrorFlowchartRendering`).
Its flow overlay starts one segment below the rows' connectors, so it passes each connector
before turning and ends in the middle of the last block.
A `return` within a method (`FlowShape.Return`) is drawn as the method's end; its path goes on hidden
(`FlowStroke.Hidden`, which whatever continues it keeps), so the closing rows after it keep their shapes without drawing
a flow no run takes.
An `else if` (`elif`) chain keeps three columns (`FlowLine.Regroup` rows): the first `else if`
(`FlowShape.ElseIfSplit`) crosses the decision's paths, deactivates the finished branch (yellow) in the
first column and splits the path taken on into the nested decision; each later one
(`ElseIfResplit`) joins the last (green) branch into the yellow column and splits the false path again; a final
`else` crosses the last two columns, and the chain ends in one union of all three (`ElseIfUnion`).
Green paths follow a true condition, red ones a false one, yellow ones stay inactive until a union.
The gutter is shown by default.

The drawings reproduce the former legacy block shapes: geometry, text positions
and colours are pinned by `BlockShapeFixtureSpec` against recorded legacy output
(`modules/client/src/test/resources/blocks/legacy-block-drawings.json`). Blocks are
drawn one control-flow segment below the overlay origin so that both align.

## Interaction

The editor edits one body at a time (`BeFocus`): `main` by default, or the function or
method chosen in the select above the workspace, with the free scripts beside it.
Definitions in the main sequence are not drawn as blocks. Classes and functions are
added through the class diagrams of the parsed languages; the block editor has none. The library's **new
variable** block asks for a name and type when dropped and assigns the type's default;
**set variable** and clicking an assignment's variable (`BlockRole.Target`) choose among
the variables the body knows (globals, parameters, locals).

Templates are dragged from the library into the nearest accepting slot (pointer
events, so touch works too); program statements move between slots or are removed
by dropping them on the library. Enter or Space on a focused template appends it.

While dragging, everything but the dragged statement is muted. `BlockDragging.decide`
inserts at the nearest accepted slot within `detachReach` pixels (default 100,
`BlockProgramEditor` parameter); farther from every slot and from where the
statement was pressed, the drop detaches it, shown by muting only the dragged
statement. Detached statements become **free scripts** (`BeFreeScripts`, core
`vm.editing.tree`): uncalled `unused_code`, `unused_code_2`, … functions in the main
sequence, as Snap! scripts without a startup hat are converted, so every language
keeps them. They are drawn stacked to the right of the main program without control
flow and are arranged automatically (no positions are stored); empty ones disappear
and the rest are renumbered after each drop.
Clicking a value opens a popup whose Apply is disabled while the text is rejected.

Tests: `BeProgramEditingSpec`, `BeExpressionBlocksSpec` (shared core),
`BlockProgramEditorSpec`, `BlockShapeFixtureSpec` (client, jsdom) and
`tools/dev/block-editor.browser.test.mjs` (Chromium).
