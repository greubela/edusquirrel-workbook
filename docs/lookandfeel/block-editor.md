# Block editor: looks and interaction

How Eva's **Blocks** tab looks and responds. Its parts, editing model and drawing are in the
[block editor architecture](../architecture/block-editor.md).

## Looks

`BlockRenderingConfig.look` chooses how blocks look; the toolbar switches it:

- **Eva** (default): shapes per data type, with the control-flow options of `BlockView` and the flowchart.
- **Snap**: Snap!'s shapes 1:1 ([`SnapBlockPaths`](../../modules/core/shared/src/main/scala/it/evadid/vm/blocks/SnapBlockPaths.scala)
  follows Snap's `blocks.js`, scaled by font size), every script statement a command, category colours, a green-flag hat
  on `main`, no control-flow drawing or placeholder rows (`BlockView.in`). The library groups blocks behind Snap's
  category buttons, by [`SnapPalette`](../../modules/core/shared/src/main/scala/it/evadid/vm/state/snap/SnapPalette.scala)
  as the native editor's grouped palette does. Labels stay Eva's: deliberately, only the shapes follow Snap.

Both looks edit through the same roles (slots, statements, values, variables).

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
