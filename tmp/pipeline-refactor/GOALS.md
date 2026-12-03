# Finishing the pipeline and editor refactor: goals, status, plan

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

Decision:
- "Do not commit a change if it would be re-written automatically" contradicts DESIGN.md ("replacement warnings, not a
  size"). With the Parsed AST in the state (goal 6) the committed answer keeps the student's text, so committing never
  rewrites it; patterns only apply on conversion. Proposal: commit everything that reads (Easy), and show the warning;
  hold back only Unreadable/Impossible. If "rewritten" means the editor text is replaced by the normalized form after a
  commit, a new size `Rewritten` is needed instead.
- Persisting drafts: with local drafts, uncommitted text is lost on reload (at most the last second, plus Impossible
  drafts). Accept, or keep drafts in browser-local storage per element.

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
- Legacy: `ProgrammingStateJavaStructured`/`…PythonStructured` become read-only legacy classes of the deployed schema
  (`definedClasses`, `usesDependencies`; `main` and `DEPLOYED_FOR_GDP_DO_NOT_CHANGE` still write it). The `andre-dev`
  schema (`metaInformation`, `uncommitted`) was never deployed, so by the persisted-data policy it is dropped, then
  converted through one public route `ProgrammingStateConverter.fromLegacy(state): PipelineResult[InternalRepresentation]`
  (join text, parse). Editors accept any `ProgrammingState` and push only the new state.
- Python's visibilities (module meta) must survive: keep them in `RawModule.meta` of the representation.

Decision / reasons to deviate:
- **Persist text, not the AST.** Serializing `Program[ParsedAstElement]` ties saved answers to node classes: every AST
  change would invalidate stored data (LAYERED_PIPELINE A.1 and DESIGN.md "Long-term state shape" already rejected
  this). The codec writes the `RawProgram` (module texts + meta + dependencies) and reads it back through the cached
  parse step, so the in-memory value still carries `parsed`. Zipping is then unnecessary: source text is far smaller
  than a zipped AST JSON; compress the history payload as a whole if storage matters.
- **Hard conversion rule:** AGENTS.md forbids converter 3 to "print and re-read raw text". For a state whose content
  *is* the Parsed tree of text, writing text and parsing it is the only way that keeps spans, unless writers build
  trees (rejected by WRITE_PIPELINES "the converter emits strings"). Proposal: amend the rule for this state.
- Snap and BeExpression keep their states; `associatedLanguage` restricted to Java/Python.

## Order of work

1. Goal 6 core: state, codec (text-based), legacy route, `fromRaw` returning `PipelineResult`; route the state through
   `ProgrammingStateDerivations`/converter. Snapshot spec for the new persisted format.
2. Goal 2 result shape: pattern ids, layer grouping, unsupported diagnostics; `ConversionResult` → `PipelineResult`.
3. One draft analysis (worker) shared by gutter, tabs and UML (goals 3–5).
4. Editor state (goal 3): local `Var` keyed by definition path; commits write the new state; delete `uncommitted`,
   TEMPORARY handling, `CommittedAnswer` lens. Doc: `docs/code-component-editor-commits.md`.
5. Goal 1 clean-up: move remaining text readers onto the Parsed layer; delete the structure step and leftovers.
