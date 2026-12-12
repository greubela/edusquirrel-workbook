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

- Unified programming exercises derive their palette from `ProgrammingEditorConfig`: dependencies, permitted callables and language structures. `SnapCodeEditorConfig.forProgramming` maps these rules to supported native blocks. `forPalette` remains for standalone editors and the separate sorting interaction.
- Presentation belongs in `homepage/css/editors.css` and shared CSS.
- `resources/programs/20260212TurtleStitch` is a deliberately pinned, complete copy of TurtleStitch: our adapters rely on its exact API, so it is not followed dynamically, and it stays as original as possible (files our code does not load are kept; `adjusted/` holds the replaced ones) until the editor is reimplemented in Scala.js.
- Review bundled `gui.js` category/layout patches when upgrading Snap; exercise tabs keep their registration order (Snap sorts custom categories alphabetically).
- Drawings and console output come from [program analysis and execution](program-analysis-and-execution.md), not from the editor; the editor owns no execution service.

## Student interactions

`SnapCodeEditorConfig.interactions` ([`SnapInteractions`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/SnapEditor/SnapInteractions.scala))
allow-lists the right-click menu entries (`SnapMenuEntry`) and features (`SnapFeature`) a student may use. The
default, `SnapInteractions.Building`, allows only building the program from blocks; running scripts in the editor,
exports, code views and help stay closed (Eva's run panel is unaffected).

```scala
config.copy(interactions = SnapInteractions.Building.copy(
  menuEntries = SnapInteractions.Building.menuEntries + SnapMenuEntry.AddComment))
```

Existing custom block definitions stay editable (`edit...`, `delete block definition...`) in every exercise, also where
`ProgramStructure.Functions` is not allowed and the palette offers no Make-a-Block button
([`SnapCustomBlockMenus`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/SnapEditor/SnapCustomBlockMenus.scala)).

Menu entries no case names stay hidden, a menu left empty does not open, esc always stops scripts and keys no
feature names count as running scripts ("when key pressed"). `SnapInteractionGuard` enforces this per Morphic world on
Snap's shared prototypes, so previews behave natively.
The IDE's parts, such as the headline's green flag, belong to `SnapEditorParts`. The exercise sets them; Eva offers no
switches for them, as the editor shows only what editing the program needs (no headline, stage or sprite controls).

## Exercise permissions and palette

See [programming exercises](programming-exercises.md) for the shared model and authoring examples.
Workbook authors configure language-neutral rules rather than Snap selector lists:

```scala
val rules = ProgrammingEditorConfig(
  allowedDependencies = Seq(KnownDependencies.turtle),
  allowedStructures = Set(ProgramStructure.Repeat),
  allowedCommands = Some(Set(
    BeCallableReference.turtle("forward"), BeCallableReference.turtle("right")
  ))
)
val exercise = ProgrammingExercise.recreateTurtleShape(
  elementId = "draw-square",
  initProgram = initialProgram,
  desiredResult = targetShape,
  editorConfig = rules
)
```

`allowedCommands = None` offers the supported blocks for every function of the selected
libraries; `Some(Set.empty)` allows no library commands. The allow-list uses resolved
callables, including owner and parameter types, so aliases refer to the same command.
Function and variable capabilities control their creation buttons as well as native blocks.
The blocks appear in one list; `groupedPalette = true` shows them in tabs by the category Snap stores for each
block (`SnapCodeEditorConfig.groupedBy`, read when the editor opens), arranged by
[`SnapPalette`](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/state/snap/SnapPalette.scala)
as the block editor's Snap look is: lists and the creation buttons under Variables.
A green-flag start is always available. Existing imported code stays in the project.

`ProgrammingPermissionsGrader` independently checks the parsed program, including unused
function bodies. Java/Python typing is unrestricted: disallowed calls and structures remain
saved and receive a failed grade. An unsupported or unparseable program cannot pass.
The editor never deletes or rewrites code to enforce these rules.

Standalone Snap editors can still use `ProgrammingEditorPalette` and `PaletteLayout`
with `SnapCodeEditorConfig.forPalette`; those presentation presets are not the unified
exercise's source of permissions.

## Command usage limits

`ProgrammingEditorConfig.maxCommandUsage` has independent maps keyed by resolved callables:

```scala
val forward = BeCallableReference.turtle("forward")
val limits = MaxCommandUsage(
  occurrencesInCode = Map(forward -> 1),
  callsDuringExecution = Map(forward -> 4)
)
```

This permits one authored forward call reused up to four times. Missing entries are unlimited;
zero forbids usage and negative maxima are invalid. References can also be constructed from
`BeDefineFunction` using `BeCallableReference.of`, including user-defined functions.

Static checks include unused bodies and both conditional branches, without running the program.
Runtime checks use call counts from the existing bounded `BeProgramInterpreter`, including nested
and recursive calls, and require a completed run. Partial or failed runs produce a grading error.
Each limit has its own required grader and result. Turtle limits retain the deployed
`TurtleCommandUsageGrader` identities; other callable limits use `CommandUsageGrader`.
Control structures are checked by permissions and structure graders, not by callable usage counts.

## Verification

```sh
sbt 'coreJVM/testOnly *ProgrammingState*Spec *SnapExpressionSupportSpec *SnapTurtleCatalogSpec'
sbt 'client/testOnly *SnapCodeEditor*Spec *SnapInteractionsSpec *SnapProjectBindingSpec *SnapLanguageSpec *EvaEditorSpec'
npm run test:workbooks -- snap-language
```
