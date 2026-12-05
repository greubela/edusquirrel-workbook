# Snap editor design

The native adapter in `webElements/editor/code/SnapEditor` has three owners: `SnapMorphicSession` (mounted IDE/world,
asynchronous lifecycle), `SnapPaletteInstaller` (installs and releases exercise palettes) and `SnapPreviewRenderer`
(temporary IDE/world instances, destroyed in `finally`). `SnapProjectRuntime` shares stateless project/bootstrap
operations. Live handles and scheduling state belong to one `Var[SnapSessionResources]` per session.

## State, loading and ownership

- Snap edits a `Var[Option[ProgrammingStateSnapStructured]]` view of Eva's central answer (`None` while not shown as
  Snap) and publishes only meaningful changes: generated media and XML spelling are ignored; selectors, inputs,
  authored assets and script layout count. The [typed model](snap-scala-model.md) is lossless; never replace it with a
  Python/Java conversion.
- `SnapProjectBinding` writes polled Snap edits into the view and opens other values in Snap. It remembers the shown
  answer and Snap's serialization of it, so normalization and regenerated images are not edits.
- The facade shares runtime readiness; preloading creates no IDE or world ([startup loading](browser-startup-loading.md)).
  Each mounted editor owns its canvas, IDE and world; unmount flushes pending edits and destroys native handles; late
  callbacks are ignored. Static previews use temporary IDEs and preserve Morphic's shared keyboard state.

## Human language

- Editors and previews take a `Signal[HumanLanguage]`, normally `fullInfo.signals.currentLanguage` (default
  `Val(English)` for standalone use); it overrides Snap's saved language preference.
- The [facade](../modules/core/js/src/main/scala/it/evadid/facades/Snap.scala) loads and caches dictionaries before drawing and maps all workbook languages
  explicitly (`ua`, `dk`, `ru`, …); do not derive codes from `nameAbbr`.
- Previews redraw on a change; live editors use native `reflectLanguage`, then exercise libraries are reapplied.
- Serialization runs with an English translator and restores the display locale in `finally`; language-only refreshes
  produce no answer update. Learner-authored names stay unchanged.

## Presentation and execution

- `ProgrammingEditorPalette.layout` selects exercise libraries and blocks; regular and turtle renderers map it to
  native tabs with `SnapCodeEditorConfig.forPalette` (so Embroidery shows Motion, Pen, Embroidery and Control). Mixed
  layouts use one tab without category buttons.
- Styles belong in `homepage/css/editors.css` and shared CSS. Review the bundled `gui.js` category/layout patches when
  upgrading Snap.
- Drawings and console output come from [program analysis and execution](program-analysis-and-execution.md); the
  editor owns no execution service.

## Exercise-specific palettes

Set `ProgrammingEditorPalette.Custom` in the exercise's `availablePalette`:

```scala
TurtleRecreateShapeInteraction(
  elementId = "draw-square",
  initProgram = initialProgram,
  desiredResult = targetShape,
  availablePalette = ProgrammingEditorPalette.Custom(
    PaletteLayout.Mixed(List("receiveGo", "forward", "turn", "doRepeat"))
  ),
  maxCommandUsage = MaxCommandUsage()
)
```

| Layout | Meaning |
| --- | --- |
| `Mixed(selectors)` | **Snap selectors** from `SnapPaletteCatalog` (right turn is `turn`, not `right`), including list blocks (`SnapPaletteCatalog.ListSelectors`); `Mixed(Nil)` is an explicit empty palette |
| `CatalogTabs(List(PaletteTab.Motion, …))` | Whole shared-catalog categories; nonempty and unique (avoids Snap's fallback to its full palette) |
| `NativeSnap` | Native categories; not Python-compatible |

`ProgrammingEditorPalette.Lists` combines list blocks with control, operator and variable blocks and Make a block.
Uncatalogued selectors are rejected on construction and deserialization; supporting a new one means adding it to the
catalogue and reviewing its conversion support. Python compatibility is derived from the layout. Palettes control the
offered blocks only, not acceptance of programs or grading constraints.

## Command usage limits

Recreate-shape exercises set `maxCommandUsage` with two independent maps:

```scala
maxCommandUsage = MaxCommandUsage(
  occurrencesInCode = Map("forward" -> 1),
  callsDuringExecution = Map("forward" -> 4, "right" -> 4)
)
```

- A missing entry is unlimited, zero forbids, negatives are invalid; `MaxCommandUsage()` adds no limits.
- Each entry creates its own required, always-running `TurtleCommandUsageGrader` with a stable identity; the shape
  grader is independent.
- Source occurrences include unused function bodies and both branches, without executing. Execution counts only calls
  made, in the bounded turtle analysis; a failed or truncated run is a grading error, never a pass.
- Keys are turtle commands resolved through `TurtleCommand` (`fd`, `forward`, `turn`, `gotoXY`); control blocks such
  as `doRepeat` are rejected, not ignored.

## Verification

```sh
sbt 'coreJVM/testOnly *ProgrammingState*Spec *SnapExpressionSupportSpec *SnapTurtleCatalogSpec'
sbt 'coreJS/testOnly *ProgrammingState*Spec *SnapExpressionSupportSpec *SnapTurtleCatalogSpec'
sbt 'client/testOnly *SnapCodeEditor*Spec *SnapProjectBindingSpec *SnapLanguageSpec *EvaEditorSpec'
npm run test:workbooks -- snap-language
```
