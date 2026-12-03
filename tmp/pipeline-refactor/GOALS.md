# Finishing the pipeline and editor refactor: goals, status, plan

## Decisions of 2026-12-03 (binding)

- D1 Persist text, not the AST: `ProgrammingStateInternalRepresentation`'s codec writes its `RawProgram` (module
  texts, module meta, dependencies) and reads it through the cached parse step; no zipped AST JSON.
- D2 Converter 3 for the internal representation may write text and parse it again (the writers emit strings); the
  AGENTS.md hard rule is amended for this state.
- D3 Automatic commits (pause in typing) never commit a change whose reading would apply a replacement pattern (or
  make a part unsupported); such changes stay uncommitted with a gutter warning. A manual commit (`forceCommit`) commits
  them: Ctrl+S, a commit button in the editor controls, actions that need the committed program (switching
  editor/language tab, running), and closing the editor (unmount, page hidden). Buttons of such actions show a warning while a forced commit would rewrite code.
  Unreadable/Impossible changes keep their rules.
- D4 Uncommitted drafts may be lost on reload for now. Maybe later: `ProgrammingStateWithUncommittedChanges(editorState)
  extends ProgrammingState`, pushed as TEMPORARY, so a reload restores drafts.
- D5 Readers of earlier `ProgrammingState` schemas stay (AGENTS.md persisted-data exception): the deployed schema and
  the pre-refactor meta-information schema of `ProgrammingStateJavaStructured`/`…PythonStructured`, both re-read from
  their program text.
- D6 A state is self-contained: it carries its dependencies (`Set[BeDependency]`, persisted by name; in the internal
  representation as its `RawProgram.dependencies`), and nothing else from the exercise defines its meaning.
  `ProgrammingEnvironment` and `ProgrammingLibrary` go away: the exercise configures its starting answer's dependencies,
  graders and annotators read the state alone (no `inEnvironment`, no per-environment derivations cache). There is no
  name dictionary: multilingual names come from the dependencies' own definitions (`BeEntityName` spellings); an
  exercise that wants translated names for its own definitions provides them as an explicit module (a dependency),
  otherwise its template is single-language. `UnifyNames` and `ProgrammingEnvironment.names` are removed. Raw text
  without a context has no dependencies; detection of called libraries becomes a pipeline result, which editors or
  exercises add explicitly. Legacy `usesDependencies` become the dependencies. Accepted consequence: context-free
  text calling `forward()` reads as an unknown dependency; editors pass the exercise's dependencies for pasted or
  uploaded code.
- Working rule: after every step check that callers consolidate on `ProgrammingStateConverter` (extend it only with
  small, reused, atomic members) and that layers stay separate (add a layer or data structure rather than duplicate).

Status of the six goals in [USER_PROMPT.txt](USER_PROMPT.txt) (2026-12-03, base `andre-dev` at `50bb6ef7`). This file
supersedes the status lines of [DESIGN.md](DESIGN.md), [EDITORS.md](EDITORS.md) and [PORTING_PLAN.md](PORTING_PLAN.md)
§6 where they differ; [LAYERED_PIPELINE.md](LAYERED_PIPELINE.md) and [WRITE_PIPELINES.md](WRITE_PIPELINES.md) describe
the implemented layer structure.

Legend: **done** (clean), **refactor** (works, but not in the target shape), **open** (not implemented),
**decision** (needs the user's choice before work).

## 1. One pipeline, atomic cached steps, small public API

Done:
- Layers Raw → Parsed → Normalized → Adjusted → Language independent → BeExpression, phase-indexed node families
  (`JavaAst`, `PythonAst`, `Phase`), `LanguageFrontend` steps assembled only in `Pipelines` (`private[vm]`), writers
  per language (`LanguageWriter`, `ProjectLayout`). Caches are `AsyncDataCache` (`cached`/`cachedBy` per layer).
- Public API `ProgrammingStateConverter` (read, toBeExpression(Async), comparable, declarations, diagnostics, toRaw,
  toBytes, written, fragment, Snap, UML, entry function). Callers outside `vm` use only it.

Refactor:
- Two parallel reading front doors remain inside `vm`: the token-level structure step (`vm/parsing/source`:
  `SourceParsing`, `JavaStructureStep`, `PythonStructureStep`, `StructuredProgramConversions.javaParts/pythonParts`)
  and the frontends' `parse`. Editors' raw splitting, `fromRaw`, `ProgramCommits`/`OwnerSources`,
  `JavaMethodEditing`/`PythonMethodEditing`, `mergeInto` and `KnownDependencies.detectedIn` read text again outside the
  layered route. Target: all of them read the cached Parsed layer (`SourceProgram[Node[Parsed]]`); delete the structure
  step afterwards (it is DESIGN.md plan step 4, still unfinished).
- `ProgrammingStateDerivations` is a second API (per-state lazy vals: `expression`, `javaCode`, `convertToLanguage`,
  `appliedPatterns`) beside `ProgrammingStateConverter`; it re-joins a state to one text and reads it again. With goal 6
  it shrinks to "state → RawProgram/Parsed, then the converter".
- `ConversionResult`/`ConversionInfo` (strings, ad-hoc warnings such as integer width and dropped comments computed in
  `convertToLanguage`) duplicate `PipelineResult`/`StepDiagnostics`. Target: those warnings become step diagnostics of
  the writing steps; `convertToLanguage` returns `PipelineResult`.
- The layers are not yet `private[conversion]` (LAYERED_PIPELINE B.6): editing, analysis and flowchart gutters read
  Parsed trees directly. Acceptable once they read them through one cached accessor.
- Remaining removals: `CppParser`, `BeExpressionToLispString`, `TopLevelSplitter`, `PerReading`, `SnapProjectXml` are
  gone. Left: `SnapCustomBlockMerge` (used by `BeToSnap`), `LegacyPayload` (stays, goal 6), the structure step.

Duplicates and leftovers (sweep of 2026-12-03):
- Raw text → state never runs the pipeline: `ProgrammingStateJavaStructured.fromRaw`/`…PythonStructured.fromRaw` split
  with `StructuredProgramConversions` and wrap loose Java code into `Main.main` — the reverse of
  `MoveMainMethodsToGlobalCode`, which the pipeline then applies again.
- `KnownDependencies.detectedIn` re-tokenizes (`SourceCalls`, plus a regex over Python import lines) to find libraries
  in uncompilable text; the Adjusted/lowered layer could report used libraries instead.
- Main detection three times: `ProgramEntryPoint` (regex `…main()`), `RemoveMainGuard`, `MoveMainMethodsToGlobalCode`.
- `SourceParsing.parse` called directly (bypassing the facade) in `ProgrammingStateDerivations`, `JavaProjectExport`,
  the flowchart gutters, `StructuredProgramConversions`, `Java/PythonSourceWarnings`; `JavaSource`/`PythonSource`/
  `SnapSource` reach into `Pipelines` and keep their own per-environment caches.
- Two lexers: `layer/CodeLexer` (grammars) and `parsing/source/SourceTokens` (structure step).
- Pattern order is a list for Python (`PythonSourcePatterns.all`) and neutral (`NeutralPatterns.all`) but hard-coded in
  `JavaFrontend`; make each layer's patterns an explicit ordered list per frontend.
- Client heuristics re-parse Python (`BlockFeedbackFeedbackBuilder` unused imports, `QualityGate` line prefixes).
- API members unused outside `vm/conversion`: `readProject`, `toRaw`, `toBytes`, `toBeExpressionAsync`, `comparable`,
  `declarations`, `diagnostics` — the editors should use `diagnostics`/`toBeExpressionAsync` (goals 3–5).

## 2. Explicit replacement patterns, results with every transformation per step

Done:
- `ReplacementPattern`/`SameTypePattern` with id and description; pattern steps report each application as an
  `AppliedPattern` diagnostic (`PipelineDiagnosticKind.AppliedPattern`) with its location; `PipelineResult.warnings`
  is `Vector[StepDiagnostics]` in step order; `ReadProgram.appliedPatterns`; `Origin.Replaced(step, of)`.

- Each same-layer pattern is its own step (step id = pattern id, `PipelineSteps.pattern`); the phase rewrites report
  the sugar they remove (`NormalizeJava`: compound assignment, `++`) and `adjust` reports every unsupported part, all
  as `AppliedPattern` diagnostics.

Refactor / open:
- Phase rewrites report several kinds of change under one step id (`AppliedPattern.patternId` = step id); give such
  diagnostics their own pattern id so the UI can name the change, not the step.
- Group by layer, not only by step: add the layer (`Phase` or neutral/binding) to `PipelineStepInfo`, so the UI can
  show "Normalized: 2 changes, Adjusted: 1 unsupported part".
- Callers that drop the result: `ProgrammingState.fromRaw` (returns a bare state), `ProgrammingStateDerivations.expression`
  (`orThrow`), `convertToLanguage` (see §1). The new state constructor (goal 6) returns `PipelineResult[state]`.
- Writing steps report little: losses on writing (integer width, comments in Snap) are ad-hoc `ConversionInfo`s.

## 3. Editor state, timed commits, warnings, highlighting

Done (on the current state model):
- Uncommitted backgrounds (`SourceDiff`, `UncommittedChanges`, `CodeMirrorChangeMarks`) and red underlines for
  unreadable code; gutter notes for transformations (`ProgramTransformations` → `CodeMirrorLineNotes`).
- Commit by size (`ProgramCommits`, `CommitSize`: Easy/Unreadable/Impossible), ~1 s debounce
  (`CommittedAnswer.binders`), Unreadable on unmount/page hide/language switch/run; importance TEMPORARY/MINOR/MAJOR
  (`ProgrammingState.importance`). Docs: `docs/eva-editor-programming-state.md` "State and conversion".

Differs from the requested design (refactor):
- Drafts live in the **central** answer (`uncommitted` field), pushed as TEMPORARY after CodeMirror's 400 ms buffer;
  requested: a local `Var[CodeComponentEditorState]`, central Var written only on commits. Moving drafts local removes
  the TEMPORARY channel and the `uncommitted` field from the persisted states.
- Commit runs synchronously on the UI thread after an Airstream `debounce`; requested: a `Future` that waits 1 s and
  compares the editor state reference. Note: in Scala.js a Future is still the UI thread; the expensive part (read to
  BeExpression) must run in the worker or be cached so the check is cheap. Keep `debounce` + stale-check
  (`flatMapSwitch`) — equivalent behaviour without a captured mutable reference.
- Transformations are computed only for MAJOR answers (annotation `RUN_ON_MAJOR`); requested: for the draft, before
  committing. The editor must run the pipeline on the candidate commit.
- `StructureDefinition(kind, name)` cannot key drafts: no owner path, no overload parameters. Use a definition path
  (`[class Main, function draw(int)]`) as DESIGN.md "Editor commits" agreed; Python module code is its own owner.

Decided: D3 (no automatic commit of changes the reading rewrites; `forceCommit` on Ctrl+S, a button, tab switch and
run, with warnings on those buttons) and D4 (drafts may be lost on reload for now).

## 4. Language tabs disabled until analysed, warning icon when lossy

Open. Tabs are enabled by default; availability is computed only on hover/focus (`EvaConversionController.blockedBy`),
and failures disable a tab with a reason. Missing: disabled until the analysis of the current committed answer ran;
a warning icon beside the target language icon when the analysis reports applied patterns, unsupported parts or
conversion warnings. Implementation: one analysis signal per committed answer (worker/Future, `AsyncDataCache` keyed
by state) producing `PipelineResult[ReadProgram]` plus the per-target writing diagnostics; `HtmlTabbedElement` gets a
tri-state availability (pending/clean/with warnings/blocked).

## 5. UML warnings for code that changes when converted

Done for committed MAJOR answers (`UncommittedMarks.diagramNotes`, `UmlClassDiagram.entityAt` by line). Refactor:
feed it from the same draft analysis as goal 3/4 and locate by `Origin`/definition path instead of by line through
the printed program.

## 6. `ProgrammingStateInternalRepresentation` for Java and Python

Open; nothing exists yet. Legacy reading of the deployed schema already exists (`ProgrammingState.LegacyPayload`,
the `DEPLOYED_FOR_GDP_DO_NOT_CHANGE` schema with `usesDependencies`, re-read from text; tests
`ProgrammingStateSerializationSpec`, `LegacyProgrammingStateHistorySpec`).

Plan:
- New state `ProgrammingStateInternalRepresentation(associatedLanguage, parsed: SourceProgram[Node[Parsed]],
  availableDependencies)`: the Parsed layer of Java or Python together with its module texts (`Program[T]` alone
  cannot: nodes hold spans, the text is kept once per module). Its converters are the pipeline's: `fromRaw` = parse
  step; to BeExpression = the rest of the route from Parsed (`Pipelines.java.fromParsed`, cached); from BeExpression =
  writer then parse step.
- Legacy (D5): `ProgrammingStateJavaStructured`/`…PythonStructured` become read-only legacy schemas (deployed and
  pre-refactor meta information), then
  converted through one public route `ProgrammingStateConverter.fromLegacy(state): PipelineResult[InternalRepresentation]`
  (join text, parse). Editors accept any `ProgrammingState` and push only the new state.
- Python's visibilities (module meta) must survive: keep them in `RawModule.meta` of the representation.

Decided: D1 (persist the `RawProgram` text, read through the cached parse step; no zipped AST) and D2 (converter 3
writes text and parses it). Snap and BeExpression keep their states; `associatedLanguage` is Java or Python.

## Order of work (streams)

PRs (stacked, drafts): base `claude/relaxed-gates-hky99j` → `andre-dev` (greubela/edusquirrel-workbook#766);
S1 `claude/pipeline-s1-internal-representation` (#767) and S2 `claude/pipeline-s2-layered-diagnostics` (#768) into
the base; later streams get their own branch and PR into the base, which merges each finished stream.

- **S1 State (goal 6):** `ProgrammingStateInternalRepresentation` with its text codec and snapshot spec; legacy schemas
  read-only and converted via `ProgrammingStateConverter`; `fromRaw` and the three converters on the pipeline;
  derivations, graders, workbooks and editors' state views switched to the new state.
- **S2 Results (goal 2, parts of goal 1):** pattern ids per change, layer in `PipelineStepInfo`, ordered pattern lists per
  frontend, writing losses as step diagnostics, `ConversionResult` replaced by `PipelineResult`; one main detection.
- **S3 Analysis and tabs (goals 4, 5):** one draft analysis on the API (what reading applies, per definition, and what
  writing each target language reports), run off the UI thread and cached; tabs disabled until analysed, warning icon;
  UML notes from it.
- **S4 Editor (goal 3), after S1:** local `Var[CodeComponentEditorState]` keyed by definition paths; automatic commits by
  size without rewrites, `forceCommit`; delete `uncommitted`, `CommittedAnswer`'s lens, TEMPORARY handling; doc.
- **S6 Self-contained states (D6), after S1/S2:** remove `ProgrammingEnvironment`/`ProgrammingLibrary`/names and
  `inEnvironment`; graders, annotators, workbooks and the pipeline read dependencies from the state; library detection
  as a result instead of a text scan. Class diagrams draw the «library» boxes straight from the state's dependencies
  (no `KnownDependencies.providedIn(…, environment)` filter), whether or not the program parses; only the «unknown»
  box still comes from the analysis, as its own diagram input (not merged into the library boxes), so it renders in
  its own style and can show a pending state while the analysis runs.
- **S5 Clean-up (goal 1), after S1/S4:** text readers on the Parsed layer; delete the structure step
  (`vm/parsing/source` splitting, `StructuredProgramConversions`), `SourceTokens`, `detectedIn` re-tokenizing,
  `SnapCustomBlockMerge`; layers `private[conversion]` where possible.
