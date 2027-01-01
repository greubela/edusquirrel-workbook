# Snap editor design

The native adapter in `webElements/editor/code/snap` has three owners: `SnapMorphicSession` (mounted IDE/world,
asynchronous lifecycle), `SnapPaletteInstaller` (installs and releases exercise palettes) and `SnapPreviewRenderer`
(one IDE and world that all previews share, kept while the page is open). `SnapProjectRuntime` shares stateless
project/bootstrap operations. Live handles and scheduling state belong to one `Var[SnapSessionResources]` per session.

## State, loading and ownership

- Snap edits a `Var[Option[ProgrammingStateSnapStructured]]` view of Eva's central answer (`None` while not shown as
  Snap) and publishes only meaningful changes: generated media and XML spelling are ignored; selectors, inputs,
  authored assets and script layout count. The [typed model](snap-project-model.md) is lossless; never replace it with a
  Python/Java conversion.
- `SnapProjectBinding` writes polled Snap edits into the view and opens other values in Snap. It remembers the shown
  answer and Snap's serialization of it, so normalization and regenerated images are not edits.
- The facade shares runtime readiness; preloading creates no IDE or world ([startup loading](browser-startup-loading.md)).
  Each mounted editor owns its canvas, IDE and world; unmount flushes pending edits and destroys native handles; late
  callbacks are ignored. Static previews share one IDE, which opens each preview's project anew and skips Snap's
  check for empty palette categories (a preview shows no palette); they preserve Morphic's shared keyboard state.

## Human language

- Editors and previews take a `Signal[HumanLanguage]`, normally `fullInfo.signals.currentLanguage` (default
  `Val(English)` for standalone use); it overrides Snap's saved language preference.
- The [facade](../../modules/core/js/src/main/scala/it/evadid/facades/Snap.scala) loads and caches dictionaries before drawing and maps all workbook languages
  explicitly (`ua`, `dk`, `ru`, …); do not derive codes from `nameAbbr`.
- Previews redraw on a change; live editors use native `reflectLanguage`, then exercise libraries are reapplied.
- Serialization runs with an English translator and restores the display locale in `finally`; language-only refreshes
  produce no answer update. Learner-authored names stay unchanged.

## Presentation and execution

- Presentation belongs in `homepage/css/editors.css` and shared CSS.
- `resources/programs/20260212TurtleStitch/turtlestitchsrc` is Snap 12.4.6 as published, pinned because our adapters
  rely on its exact API; `locale/` holds Snap's translations with TurtleStitch's labels added. Do not edit Snap's files:
  every adaptation is a [`SnapPrototypePatch`](../../modules/core/js/src/main/scala/it/evadid/facades/SnapPrototypePatch.scala),
  so upgrading Snap means replacing the files and checking the patches. The facade patches the whole runtime once
  (project app names, English serialization) and passes Snap its resource `path`; the client patches the rest.
- What the bundled Snap lacks is data in core ([`SnapBlockCatalog`](../../modules/core/shared/src/main/scala/it/evadid/vm/state/snap/SnapBlockCatalog.scala)):
  the extra primitives, TurtleStitch's `embroidery` category and its stitch blocks, which only display TurtleStitch
  projects (no palette offers them; this Snap cannot run them). `SnapExtraPrimitives` installs them, and the native
  fixture generator adds the same.
- Exercise tabs are laid out by `SnapExerciseCategories` each time Snap rebuilds the category buttons: only the tabs,
  in their registration order (Snap sorts custom categories alphabetically), in one column without Snap's scroll frame.
  Open design question: with many tabs in a low editor the column can run past the canvas and cut off the last tabs;
  it is left so because only a grouped palette (`groupedPalette`) shows tabs and Snap has about ten categories.
- Pointer positions need no correction: `SnapCanvasLayout` keeps the canvas's CSS and bitmap sizes equal.
- Directions follow Python's turtle (0 = right, counterclockwise), as Eva runs them: `SnapHeadingConvention` gives
  `point in direction` the turtle's menu values, a mirrored dial and the default 0, without changing Snap's files.
- Drawings and console output come from [program analysis and execution](program-analysis-and-execution.md), not from the editor; the editor owns no execution service.

## Student interactions

`SnapCodeEditorConfig.interactions` ([`SnapInteractions`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/snap/SnapInteractions.scala))
allow-lists the right-click menu entries (`SnapMenuEntry`) and features (`SnapFeature`) a student may use. The
default, `SnapInteractions.Building`, allows only building the program from blocks; running scripts in the editor,
exports, code views and help stay closed (Eva's run panel is unaffected).

```scala
config.copy(interactions = SnapInteractions.Building.copy(
  menuEntries = SnapInteractions.Building.menuEntries + SnapMenuEntry.AddComment))
```

Students edit a custom block directly in its [tile](#function-tiles); no menu offers `edit...`, which Snap would also show
on its own blocks. Deleting a definition (`delete block definition...`) stays possible in every exercise, also where
`ProgramStructure.Functions` is not allowed and the palette offers no Make-a-Block button
([`SnapCustomBlockMenus`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/snap/SnapCustomBlockMenus.scala)).

Menu entries no case names stay hidden, a menu left empty does not open, esc always stops scripts and keys no
feature names count as running scripts ("when key pressed"). `SnapInteractionGuard` enforces this per Morphic world on
Snap's shared prototypes, so previews behave natively.
The IDE's parts, such as the headline's green flag, belong to `SnapEditorParts`. The exercise sets them, not the
opened project, and Snap's zoom buttons and zoom gestures are left out (`SnapEditorPanes`, `hideSettings`); Eva offers no
switches for them, as the editor shows only what editing the program needs (no headline, stage or sprite controls). A project's other
settings of Snap 12 (`empty`, `strict`, `locked`, a `<template>`'s language or zoom) still apply; no project of ours has them.

## Function tiles

Editors and previews show custom block definitions as tiles in the scripting area instead of block-editor dialogs:
[`SnapDefinitionTable`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/snap/SnapDefinitionTable.scala)
computes the layout (pure), [`SnapDefinitionTiles`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/snap/SnapDefinitionTiles.scala)
owns the native tiles; the session only calls `show` and, before serializing, `settle`.

- Row-wise table, three columns: green-flag scripts first, then definitions in definition order. The first six open,
  the rest folded (▸/▾); a new definition opens. Tiles and main scripts are pinned. Previews show every tile open and
  all scripts, loose ones included, in one column under each other.
- Other loose scripts move freely in a storage area below the table and move with it.
- A tile edit is written back through Snap's own `BlockEditorMorph.updateDefinition`, so serialization stays native;
  tiles are filtered out of the saved scripts. Opening a block editor (new block) reveals the tile instead.

## Exercise palette

Programming exercises configure language-neutral rules ([permissions](programming-exercises.md#permissions-and-usage-limits)),
not Snap selector lists; `SnapCodeEditorConfig.forProgramming` maps dependencies, permitted callables and structures
to supported native blocks. `allowedCommands = None` offers the supported blocks for every function of the selected
libraries; `Some(Set.empty)` allows no library commands. The allow-list uses resolved callables, including owner and
parameter types, so aliases refer to the same command. Function and variable capabilities control their creation
buttons as well as native blocks. A green-flag start is always available; existing imported code stays in the project.

The blocks appear in one list; `groupedPalette = true` shows them in tabs by the category Snap stores for each
block (`SnapCodeEditorConfig.groupedBy`, read when the editor opens), arranged by
[`SnapPalette`](../../modules/core/shared/src/main/scala/it/evadid/vm/state/snap/SnapPalette.scala)
as the block editor's Snap look is: lists and the creation buttons under Variables.

Standalone editors and the sorting interaction use the presentation presets `ProgrammingEditorPalette` and
`PaletteLayout` (`SnapCodeEditorConfig.forPalette`), which grant no permissions.

## Verification

```sh
sbt 'coreJVM/testOnly *ProgrammingState*Spec *SnapExpressionSupportSpec *SnapBlockCatalogSpec'
sbt 'client/testOnly *SnapCodeEditor*Spec *SnapInteractionsSpec *SnapProjectBindingSpec *SnapLanguageSpec *EvaEditorSpec'
npm run test:workbooks -- snap-language
npm run test:workbooks -- snap-function-tiles
```
