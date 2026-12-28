# Architecture review: open findings

Status: **to do**. Open findings of a review that read every code file (Scala, CSS, HTML, scripts and the own programs
under `resources/`) in full; tests are reviewed separately. Each finding breaks a golden rule
([AGENTS.md](../../../AGENTS.md#golden-rules)). Smaller clean-ups live in
[code-cleanup candidates](../code-cleanup/candidates.md); this file holds the cross-cutting themes and is not repeated
there. Check that a finding still holds before starting; remove it here once it is done or has its own design under
`docs/project/`.

## Recommended order

1. Import check and package cycles (section 2): a cheap check first, then the cycles one by one.
2. Language rules (section 1): the language-profile work.
3. One verdict pattern for interactions (section 4).
4. Snap adaptations in one way (section 9).
5. CSS base layer and status tokens (section 10), together with the open font-size scale.
6. One workbook register and one catalogue (section 12).

## 1. Language knowledge without one place

Goes to the language-profile work (`docs/project/language-profile/`); listed so nothing is lost.

- **Spellings of built-ins.** Beside `IntrinsicSpellings`, `JavaValues`/`PythonValues` write the same spellings by
  `match`, `BeToArduino` hard-codes output, `abs`/`sqrt`/`max`/`min`, `random` and casts, `SnapReporters` writes list,
  text and math operations by an if-chain, and `SnapBlockLowering`/`SnapUnsupported` recognise them again on reading.
- **Language switches.** About 30 places decide by `match`/`if language == …` beside `Pipelines.TextReading`
  (`ParsedProgram`, `SourceView`, `AtomarModules`, `SourceUses`, `MainEntry`, `ControlFlow`, `StructurePath`,
  `MemberCompletion`, `CodeComponentEditorState`, `ProgramEntryPoint`, `StructureWriter.of`); what a header, import or
  comment is, is decided four times. Runnable Python is built on three routes (`runnableModule`, `executionModule`,
  `pythonForExecution`).
- **Arduino copies Java.** Number model, number literals, widths (`promoted`), lexer, division and remainder, parts of
  the writer; shared C-family rules live under Java names in `javacode` (`JavaTokens`, `JavaInputLimits`,
  `JavaCountingLoops`, `JavaWholeDivision`, `NumericWidth`).
- **Snap through Python names.** `SnapBlockCatalog.canonicalPythonName`/`primitiveByPythonName`,
  `SnapExpressionSupport.pythonName(Of)` (also used by `UnitTestModule`, `BeProgramInterpreter`, `BeToSnap`), Python
  strings in `SnapBlockLowering`, two operator↔selector tables.
- **Unit tests depend on Snap.** `ProgrammingTestRunner` and `ProgrammingTestProgramObservation` take the turtle
  operations from `SnapBlockCatalog.Primitives` instead of `TurtleOperations`, and tests are checked against Snap's
  subset (`SnapExpressionSupport.validateSubset`): `dot`, `speed`, `write`, `reset`, arcs and `circle(r, extent)` stop a
  test run although [turtle operations](../../architecture/turtle-operations.md) allows them.
- **"Unsupported" decided twice.** Java in `JavaUnsupported` and `JavaToNeutral`, Python in `PythonUnsupported` and
  `PythonToNeutral` (partly with different conditions, partly by exception); the AST rewrite and phase-change machinery
  is copied for Python, Java and Arduino.
- **Further rules in several places.** The name rule (`JavaTokens.isNamePart` allows `$`, `ArduinoLexer` keeps its own
  keywords beside `SourceNames`), the number-text rule of `NumberText` in seven places, "the entry function is called
  main" beside `EntryFunction`, `CodeLexer` named shared but Python's lexer with `python: Boolean`.

## 2. Package boundaries and cycles

[Package structure](../../architecture/package-structure.md) says to reconsider a module if imports against the
direction keep slipping through review; they do. Direction: a static import check (like `JsonTextUsageSpec`) for the
layer order and the engine rules, then resolve the cycles.

- **`vm`:** `state` ↔ `conversion` (`SnapPaletteCatalog`/`SnapBlockCatalog` ↔ `snapcode`), `conversion` ↔ `editing`
  (`PythonMethodEditing.module` in the UML views, `BeProgramStructure` in `SnapWritingPatterns`), `diagnostics` ↔
  `conversion.layer` (the general text factory `Messages` sits in `layer/PipelineResult.scala`), `execution` ↔
  `analysis`, `analysis` ↔ `views`; `layer` imports the language packages through `Children`, `Declarations`,
  `Scopes`.
- **`workbook`:** `elements.structure` ↔ `reports`, `elements` → `interactions.programming`, `control` ↔ `sync`
  (`SyncPhases`), `GdpDeployedData` in `interactions.programming` serves every format. `workbook.abstractions` imports
  concrete interactions beyond the documented `InteractionFormat` exception (grader and scaffolder registries,
  `AnnotationFormat`, `ExecutionContextInformation`, the closed `AnnotationRequest`, `PlainAnswer`, chat types in
  `ScaffoldingEvidence`).
- **CodeMirror in `core.facades`.** `CodeMirrorRuntime` and `internal/*` (about 2000 lines) hold DOM, ARIA, theme
  detection and `var` fields and import `vm`; typed Scala data travels through untyped JS objects and back so that
  browser tests have a global facade. Also misplaced: `SvgLaminarRenderer` (DOM) in core/js, `CodeIndentation` under
  `facades`, `SyncLogger` and Snap script parsers in `core`, block shapes in the generic `SvgPathBuilder`, `CodeSmell`
  and `SqlBlocks` in `vm.conversion`, `SudokuGrid` in `vm.execution.data`, `evacuation.core` importing
  `evacuationFlow`.
- **Client:** shared parts (`CodeView`, `ProgrammingLanguageTab`, `EditorAppearance`) live in `eva`; `eva` and
  `component` import each other; step and turtle panels live in `interactionRenderer` but serve the Eva debugger.

## 3. Rules in the client that belong in core

- **Grader texts.** `GradingTexts` picks description and feedback by a type switch over all grader classes, and the
  violations of the permissions and protected-function graders are recomputed for display. Direction: the grader's
  assessment carries what it found.
- **Editing.** Block-editor drop decisions (`BlockDragging`, `DropDecision`, `Placement`), `OwnerSources`/`OwnerText`
  (beside `ProgramOwners` in `vm.editing`), `CodeComponentNavigation.Position`, the staleness rule of commits in six
  variants in `CodeComponentCommits`.
- **Conversion and runs.** `EvaConversionController.targetOf`/`Analysed`, `ProgramRunState.of`, the conversion choice
  in `CodeView`, the Snap palette from task permissions in `SnapCodeEditorConfig.forProgramming` (doubling core's
  selector lists), the flowchart gutter layout and its second mapping of control-flow lines to `FlowLine`
  (`CodeMirrorFlowchartGutter`).
- **Interactions.** Compression editing steps, plot and evacuation limits rebuilt (`PlotAnswer.maxPoints`,
  `EvacuationRun.stepsUntil`), the sorting replay, the Sudoku reading, "section done" and "goal reached" (doubling
  `needsMore`), progress signals in the menu view `SectionMenu`, section selection in six places.
- **Sync and startup.** `DatabaseSyncViaBackendServerHandler` (no DOM), which stored events `LocalIndexedDbEventStore`
  reads, replaces and acknowledges per context, language and level choice in `HomepageControl.withConfig`.

## 4. No common verdict pattern for interactions

- Neuron, floor plan, blockchain, QR and tables decide "passed" or progress in the renderer; `isPassed`/`isCorrect` are
  unused. `AssignmentBoard` is no `Editor[T]` and binds, grades and resets its answer itself.
- Choice (`ChoiceSelectedEvent`) and mailbox (`MailboxEvent`) keep an event log inside the answer beside
  `InteractionHistory`; compression stores progress and UI flags in the answer and its editors cast it about 75 times.
- "All correct / none / partly" exists three to four times; both hint givers look up the latest grading themselves
  instead of `gradingForState`; grader texts come in three forms (inline `LanguageMap`, language-map id,
  `MessageText`); status → icon/tone is mapped four times in the client.
- Mailbox and plot editors get the whole interaction, compression and evacuation `initial` (editor contract).
- Every interaction has a hand-written element factory; `HtmlRenderFactory` is a second type list beside
  `workbook.registry`.
- `TextInputLlmGrader` keeps its own retry loop beside `LlmHintLoop`.
- **Feedback demo.** `DemoTutorScaffolder` turns grader results into strings ("OK", "Assertion failed") that builders
  and `FunctionNameChecker` parse back, against variant A of its [design](../feedback-demo/design.md); stdout and stderr
  are always empty, so `FORMAT_OUTPUT` and several signals are dead; code-smell thresholds differ in two places; about
  60 hard-coded de/en switches.

## 5. Saved formats

- **Snap answers** are saved as a classified XML tree of about 60 `@key` classes: the format depends on the `classify`
  table, and the meta information is stored twice (header and own field).
- **The workbook editor works on JSON text:** `WorkbookEdits.rename` searches for `ElementRef…`,
  `WorkbookArchive.usedTextIds` for `LangMapId(`, repeating the codec prefixes as literals.
- Section dependencies are saved as whole objects, twice, and their codec stops with `require` once any exist;
  `EvaGraphModel` has no `@key` beside two other formats of the same graph; the `Point` codec writes coordinates as JSON
  inside strings; `.render()` bypasses `JsonText` in about nine places; the server also uses play-json.
- **Stores:** the steps around `InteractionHistoryJson.storing`/`readable` are repeated, with identical warnings, in the
  localStorage, blob, relational and IndexedDB stores; two schema models (`MySqlType`, `DatabaseSchema`) with two SQL
  type parsers; four layers of key-value abstraction in the sync package also serve the language cache and editor
  drafts; the relational layout decodes every row on each read; "latest answer with feedback" is decided twice.

## 6. State

- The live evacuation floor editor and playback run on legacy grid classes with `var` state and singleton defaults
  (`ScenarioEditorMode`, `ControllableHtmlFloorMap`, `ScenarioPlayerMode`).
- `Var`s used as cells, read with `now()` and never observed (`HomepageStartupLogic.preheatingStarted`,
  `ClientRuntimeConfig.pending`, `BlockchainMiningController`, `WorkbookJumpRail.lastJump`, hover vars, CodeMirror
  runtime, several vars per Snap session against [Snap editor](../../architecture/snap-editor.md)).
- `var` or mutable collections in the CodeMirror runtime, the QR encoder, `SnapCustomBlockRules`, the feedback demo's
  prompt and quality-gate buffers, and `MultiHashMapList` inside seemingly immutable evacuation states (its `apply`
  inserts on read).
- One answer travels as three vars (`answer`/`partialAnswer`/`temporaryAnswer`) instead of one type.

## 7. Typed text past `TextDraft`

Compression, SQL blocks, the workbook editor, plot, evacuation labels and scenario text keep their own drafts;
compression, SQL and the workbook editor write on every keystroke, and in the workbook editor each keystroke is an undo
step.

## 8. Texts and UI building blocks

- Hard-coded texts: SQL editor, `SessionCredentialsEditor`, feedback demo (`tx(en, de)`), `CompressionExperiment`.
  Language-map texts are fetched through six to eleven forms of label holders; each workbook factory has its own key
  prefix helper; generic renderers use one workbook's texts (`plantWorkshop/slideshowBack`).
- About 120 raw buttons beside `HtmlButtonElement`; block popups and `SessionCredentialsEditor` without `ModalDialog`;
  Java and Python structure dialogs solve the same task differently; three pointer-drag implementations; `Stepper` and
  `AnswerHistory.stepper`; several "after the next task" helpers (`NextTask`, `CodeMirror.inBackground`,
  `FullInfo.afterCurrentTask`, `DeferredRendering`, `PreviewTurns`); content HTML built in four ways, one sanitised;
  data URLs and Base64 in four places; login and submission with two form state models.

## 9. Snap adapted in three ways

Full copies in `resources/programs/20260212TurtleStitch/adjusted/` (about 29,000 lines for about 13 and 100 changed
lines), undocumented edits in the supposedly original `turtlestitchsrc/gui.js`, and runtime patches from Scala in four
to five idioms beside `SnapPrototypePatch`. `SnapExtraPrimitives` can already add block specs and
`SnapPrototypePatch.wrap` override the two `HandMorph` methods, so the copies could go. Ten of the eleven embroidery
block specs are dead; mouse coordinates are corrected in three places; the script load list exists three times, the
`embroidery` category four to five times; `turtlestitchsrc` is Snap 11.0.4.

## 10. CSS

- `colors.css` also holds global button and input rules inside `:root` and is imported nine times, so components defend
  their buttons with specificity tricks (about 34 rules, five patterns). Direction: tokens only, base rules once (or
  `@layer`), imports only in `workbook.css`.
- `:has()` on dialogs and editor containers in about ten places against [CSS styles](../../architecture/css-styles.md).
- Three colour systems beside `colors.css` (turtle, `--editor-*`, `--fd-*`), two status colour systems
  (`--progress-color`, `--tone`), syntax colours on raw palette steps, the status dot built six times, dialog, button
  and text-field styles several times.
- About 30 classes and tokens without users; `workbook-structure.css`, `workbook-interactions.css` and
  `workbook-header.css` collect unrelated components.

## 11. Dead code that stays for now

Kept until its owner decides: `SnapWriter.writePrepared`, `isPythonCompatibleXml` and the Snap support checks hanging on
it, large parts of `TurtlePathBuilder` and the sampling comparison in `TurtleDrawingComparison`,
`TurtleCommandExecutionInfo`, the `SvgToTurtleProgram` class, the run path `PythonTurtleCalls.Logged`/`Printed`, about
30 unread fields of `TurtleStitchProgramModel`, three element formats of `WorkbookElementFactory` used only by specs,
and main code only tests use (`successOrThrow`, `HtmlTabbedElement.selectable`, `HtmlButtonElement.withIcon`, two
`STARTUP_STRATEGY` values).

## 12. Infrastructure and embedded programs

- Two workbook catalogues (static `homepage/index.html`, Laminar `DigitalWorkbookCatalog`) and no workbook register:
  catalogue, `SiteRoute.formerFolders`, `SingleExercise` and the design workbook map name ↔ id ↔ factory each.
- MathWorld (React/TS/Vite) is built in every CI run but not by the webspace deploy; the standalone pages load
  `structure-editor.css` and with it the platform's global rules.
- `CompressionExperiment` repeats the rules of the JS original with a different metadata rule; its generators depend on
  fragile text positions. `import-phishing-mails.py` no longer produces the checked-in file.
- Deployment: the MySQL version in five places, `server.env` validated twice, library versions split between
  `build.sbt` and `project/Dependencies.scala`, the MIME table three times in `tools/dev`, dev origins in the
  production CSP of `app.html`; worker and server build the error `ExecutionClientResponse` each themselves.
