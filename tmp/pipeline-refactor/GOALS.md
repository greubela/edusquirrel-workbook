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
- D4 Saving drafts across reloads: closed, not supported (user, 2026-12-04). Uncommitted drafts are lost on reload;
  the explicit storage (commit) button saves them. No state carries uncommitted editor changes.
- D5 The only earlier schema read is data written by the DEPLOYED_FOR_GDP_DO_NOT_CHANGE version (`GdpDeployedData`,
  AGENTS.md persisted-data exception): answers re-read from their program text by `ProgrammingState.fromRaw`, runs,
  feedback references and session files. The pre-refactor meta-information schema, never deployed, is not read.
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
- D7 A Java program starts only at a `static void main(String[])` (the start-of-program rule of
  `MoveMainMethodsToGlobalCode`); a non-static `void main()` does not count, also not as a fallback for the class an
  editor opens (`ProgramEntryPoint.java`, `ProgramEntryPointSpec`). Implemented in S5 with the move of
  `vm/editing/text` onto the Parsed layer.
- D8 Unsplit drafts (user, 2026-12-04): automatic commits split held-back drafts into parts (`DraftParts`), but three
  cases stay whole on purpose: program drafts (owners added, removed or reordered), forced commits (Ctrl+S, the commit
  button, Run, language/mode switch, grading, page hidden), and a method whose signature changed (not split by
  statements). Renames commit as a change of the whole owner.
- Working rule: after every step check that callers consolidate on `ProgrammingStateConverter` (extend it only with
  small, reused, atomic members) and that layers stay separate (add a layer or data structure rather than duplicate).

## Status (2026-12-04, `claude/relaxed-gates-hky99j` at `6c027cf5c`)

All six goals and S1–S7 are done. Open:
- `readingPatterns` (the pattern catalogue) is unused outside `vm/conversion`. Done: Eva's project import
  (`ProgramImport`, `ProjectImportDialog`; [docs](../../docs/programming-conversions.md#project-imports)) reads files
  through `readProject`, pasted code through `readText`/`readState`, and reports `calledLibraries` beyond the answer's.
- Deliberate text scans remain (§1 "Left as text"); revisit only if a rule needs the tree.
- Language features beyond the layering: `d.get(k)` without a default. Done: `.jsh` reading and writing
  ([project formats](../../docs/programming-project-formats.md#java-statements-jsh); `ArchiveLayout.default` round-trips,
  `JShellExecutionSpec` agrees with JShell). Done: set algebra (see
  [programming conversions](../../docs/programming-conversions.md#sets-and-dictionaries); no symmetric difference,
  which Java's sets lack) and the interpreter's bitwise operators. Done: Turtle and System as intrinsic themes
  (`TurtleIntrinsics`, `SystemIntrinsics`, read by the binder through `IntrinsicSpellings.named`;
  [programming conversions](../../docs/programming-conversions.md#libraries-and-built-ins)). Left: Snap's block catalog
  (`SnapTurtleCatalog`: palette, input kinds, Python names of blocks) stays its own table; Snap reading still lowers
  blocks to the catalog's Python names, which the binder reads as aliases. Done: `ArchiveLayout.unusedCode`: an
  archive's unused code is its own module (`UnusedCode.java` / `unused_code.py`), read back as the `unused_code`
  functions; single texts keep the functions.
  Left: Snap's block catalog (`SnapTurtleCatalog`: palette, input kinds, Python names of blocks) stays its own table;
  Snap reading still lowers blocks to the catalog's Python names, which the binder reads as aliases. Done:
  `ArchiveLayout.unusedCode`: an archive's unused code is its own module (`UnusedCode.java` / `unused_code.py`), read
  back as the `unused_code` functions; single texts keep the functions.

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
- Public API `ProgrammingStateConverter` (Layer 0 I/O, parse, readState, read, toBeExpression, calledLibraries,
  definitionPaths, mainEntries/withEntry, conversionAnalysis, readingPatterns, fragment, writtenModule, Snap, source,
  UML, entry function; S5 removed toBeExpressionAsync, comparable, declarations, diagnostics, readingChanges and made
  written private). Callers outside `vm` use only it. The editor's project download writes through `toBytes`
  (`BlueJ` for Java, a single file for Python, Snap and Eva); `vm/projectexport` and its ZIP writer are gone, so
  `ProjectCodec` is the one project writer.
- Done (S5): one reading front door. The token-level structure step (`JavaStructureStep`, `PythonStructureStep`,
  `SourceTokens`, `SyntaxTrivia`, `StructuredProgramConversions`, `JavaSource`/`PythonSource`/`ParsedSource`) is
  deleted; editing, analyses and gutters read the cached Parsed layer (`ParsedProgram`, `SourceView`). One lexer
  (`layer/CodeLexer`). Snap's XML reader moved to `conversion/snapcode`; `vm/parsing` is gone (S5b: spans, lines,
  source identity and `SourceText` in `conversion/layer`, `SyntaxFailure` in `conversion/snapcode`).
  Step objects in `vm/conversion` are `private[vm]`; `SnapCustomBlockMerge` became the writer's `SnapRendering`.
- Done (S5c): the layers stay inside `conversion` (LAYERED_PIPELINE B.6). Node families, `Phase`, frontends, patterns,
  `Pipeline` and the Java/Python steps are `private[conversion]` (`private[vm]` only where `vm` code outside reads a
  step, see programming-conversions.md#reading-text-as-written). Outside readers take plain results from the converter:
  `controlFlow` (gutters), `uses`, `unsupportedParts`, `SourceView.statements`; `ProgramEntryPoint.java` reads
  `mainEntries` paths.

Refactor:
- Done: `ProgrammingStateDerivations` (`state.derivations`, `state.convertToLanguage`) is gone; callers use
  `ProgrammingStateConverter.toBeExpression(state)` and `convertToLanguage(state, language)`, cached per state by
  `StateConversion` (`private[conversion]`). The state's `toBeExpression`, `toJavaState`, … are their results (throwing).
- Done (S2): `ConversionResult`/`ConversionInfo` are gone; `convertToLanguage` returns `PipelineResult[ProgrammingState]`
  with reading's diagnostics and the target writer's step (`LanguageWriter.diagnostics`, `PipelineDiagnosticKind.Loss`).
  Done: the integer-width loss is Java's lowering step's `Loss` (`JavaFrontend.integerWidths`); the parts without a
  form in the target fail the target's writing step (`StateConversion`).
- Remaining removals: `CppParser`, `BeExpressionToLispString`, `TopLevelSplitter`, `PerReading`, `SnapProjectXml` are
  gone. `LegacyPayload` became `GdpDeployedData` (D5). S5 removed `SnapCustomBlockMerge` and the structure step.

Duplicates and leftovers (sweep of 2026-12-03):
- *(Done in S1/S5.)* Raw text → state never ran the pipeline (`StructuredProgramConversions` split, loose Java wrapped
  into `Main.main`). `fromRaw` is now `readState`: the parse step on the text, no wrapping; Java's verbatim library
  classes leave the text by their Parsed spans, and Python's block headers without a body get `pass` where the Parsed
  tree has them as unreadable lines or empty blocks (`PythonEmptyBodies`).
- *(Done in S6.)* `KnownDependencies.detectedIn` and `SourceCalls` are deleted; `ProgrammingStateConverter.calledLibraries`
  reports the libraries a program calls from its reading.
- Main detection (done): `ProgramEntryPoint.python` reads the started class (`Main.main()`) from `mainEntries`;
  `ProgramEntryPoint.java` opens at the `mainEntries` starts (D7: only a static `main`), else the class `Main`.
- Done (S2): each frontend's layers are one ordered list (`LayerRewrites` in `JavaFrontend`/`PythonFrontend`, `patterns`;
  `NeutralPatterns.all(environment)`), listed by `ProgrammingStateConverter.readingPatterns`; inverters removed.
- *(Done.)* Line heuristics over student text: Python feedback reads one set of facts from the text's Parsed tree as
  written (`vm.analysis.feedback.PythonSourceFacts`: imports and unused bindings, module functions and their returns,
  calls, loops, collections, statement lines), shared by `PythonStaticRules` and the client's feedback (builder,
  `QualityGate`, `BlockFeedbackService`, `PromptTemplates`, `BlockFeedbackSignals`); function names come from
  `SourceView`. Parts the grammar keeps as text (decorators, type hints, f-string fields, unreadable lines) count their
  identifiers as uses, the one text scan. `mergeIntoPython` inserts before the statement starting the main
  (`mainEntries`, then the module code's Parsed tree; a main guard included). Left as text: layout rules and metrics
  (line lengths, blank and comment lines), `PromptTemplates`' LLM observations (identity return, top-level assignment
  patterns), test-code call names in `FunctionNameChecker`, LLM-output checks in `QualityGate`, and
  `PythonModuleText.splitImports` (the Python writer's leading imports only). S5b moved the BlueJ export's classes (now
  `ProjectLayout.classes`) onto the Parsed tree.
- API members unused outside `vm/conversion`: `readingPatterns` (the pattern catalogue); `readProject` is used by the
  project import. S5 removed `toBeExpressionAsync`, `comparable`,
  `declarations`, `diagnostics` and `readingChanges` (callers use `toBeExpression(raw).stepDiagnostics` and
  `conversionAnalysis`).

## 2. Explicit replacement patterns, results with every transformation per step

Done:
- `ReplacementPattern`/`SameTypePattern` with id and description; pattern steps report each application as an
  `AppliedPattern` diagnostic (`PipelineDiagnosticKind.AppliedPattern`) with its location; `PipelineResult.warnings`
  is `Vector[StepDiagnostics]` in step order; `ReadProgram.appliedPatterns`.

- Each same-layer pattern is its own step (step id = pattern id, `PipelineSteps.pattern`); the phase rewrites report
  the sugar they remove (`NormalizeJava`: compound assignment, `++`) and `adjust` reports every unsupported part, all
  as `AppliedPattern` diagnostics.
- S2 (done): every applied-pattern diagnostic names its own `PatternId` (`PipelineDiagnosticKind.AppliedPattern(id)`,
  e.g. `java-compound-assignment`, `java-increment`, `java-unsupported-statement` with the reason as message);
  `PhaseRewrite.patterns` lists a rewrite's kinds of change, and `Origin.Replaced(pattern, of)` names the same id.
  `PipelineStepInfo` has its `PipelineLayer`; `StepDiagnostics` and `Failed` carry the step info, and
  `PipelineResult.byLayer`, `diagnostics`, `messages`, `appliedPatterns`, `failure` and `losesFunctionality` read a
  result. Writing steps report losses (`LanguageWriter.diagnostics`, `Loss`); `docs/programming-conversions.md` lists the
  ordered patterns per layer.

Refactor / open:
- Done: `readState` reads every language (converter 1); `ProgrammingState.fromRaw` is its throwing delegate, kept for
  fixed texts and tests. Previews, the sort panel and `ProgramDataTestGrader` use the results of `readState`,
  `toBeExpression(state)` and `convertToLanguage`.

Done (2026-12-03):
- Snap's normalizing and adjusting steps are explicit patterns (`SnapPatterns`: `snap-variable-getter`,
  `snap-intrinsic-helper-definitions`, `snap-timed-speech`, `snap-unsupported-block` with each block's reason), listed
  by `readingPatterns` and the docs' per-layer table.
- Diagnostics students see follow the page language (`environment.humanLanguage`): `TargetConversion.Blocked` carries
  its message in each language; the Eva notice, tab texts, tab warnings and gutter notes show it.
- Relevance (user, 2026-12-03): every pattern declares `relevant` (it changes how the source looks); all are relevant
  except Java's main move (user's decision) and those written back as read (`python-print-to-error-stream`,
  `snap-variable-getter`, `snap-intrinsic-helper-definitions`). `ConversionAnalysis` drops irrelevant applications, so
  they neither warn nor hold back automatic commits; Run shows the warning icon beside its own.

## 3. Editor state, timed commits, warnings, highlighting

Done (S4, [docs/code-component-editor-commits.md](../../docs/code-component-editor-commits.md)):
- Drafts live in the editor's local `Var[CodeComponentEditorState]` (`fullProgram`, `currentlyShowing`,
  `uncommittedChanges` keyed by `StructurePath`); the central answer is written only on commits, MAJOR when no drafts
  remain, MINOR otherwise. Removed: the `uncommitted` field, `ProgrammingState.importance`, `withShownEditsCommitted`,
  `CommittedAnswer`. The one TEMPORARY programming answer is an opened Python answer put in definition order once
  (`inDefinitionOrder`, `EvaEditorEnvironment.temporaryAnswer`): kept only while latest, not graded, saved by the next
  commit or the explicit save; nothing is written without a bound TEMPORARY Var.
- Pure commit logic in `ProgramCommits` (`drafts`/`shown`, `sizes`, `automatic`, `forced`, `rewrites`, `rebased`).
  Automatic commits run 1 s after the last draft change in a Future (`debounce` + `flatMapSwitch`, compare-and-set) and
  hold back drafts with new reading changes (`conversionAnalysis(_, Nil).reading` of the candidate minus the
  committed program's, under the draft's path). `forceCommit` on Ctrl+S, the commit button, mode/entry switches, language switch, run, grading
  (`InteractionController.requestCommit`), page hiding and unmount.
- Marks: draft backgrounds and red underlines (`UncommittedMarks`); Eva analyses the forced commit's answer, so gutter
  and diagram notes cover drafts; language tabs and Run warn while a forced commit would rewrite code.

Done (2026-12-04):
- Parts of held-back drafts commit automatically (`DraftParts`): owners' outlines, then methods' statement runs, checked
  together; D8 lists what stays whole.
- Python definition order: one linear pass keeping relative order (`DefinitionOrder`; `PythonDefinitionOrder` on the
  Parsed tree, `ModuleLayout` on the BeExpression, `WrittenProgram.classesAt`, `ProgramOwners.joinedWritten` and
  `inDefinitionOrder`); `PythonModuleText` is reduced to `splitImports`. Names in capitals keep their spelling
  (`NamingStyle.isConstant`); Python calls a class without a shared form by its name (`PythonNames.calledName`).
- `ProgramRunState`: Run, the gutter and diagram flags bind one state through `ProgramRunState.entry` (`run-entry`
  class). CodeMirror editors stay read-only until bound to the answer.
- Language dispatch only through `Pipelines.textReading`/`textModules`; converting to Snap runs `SnapWriter.document`;
  block answers hash their tree once.
- Docs: [code-component-editor-commits.md](../../docs/code-component-editor-commits.md),
  [programming-conversions.md#python-definition-order](../../docs/programming-conversions.md#python-definition-order).

Decided: D3 (no automatic commit of changes the reading rewrites; `forceCommit` on Ctrl+S, a button, tab switch and
run, with warnings on those buttons), D4 (drafts are not saved across reloads; closed 2026-12-04) and D8 (unsplit
drafts).

## 4. Language tabs disabled until analysed, warning icon when lossy

**Done (S3).** `ProgrammingStateConverter.conversionAnalysis(state, targets)` (core, serializable `ConversionAnalysis`:
reading changes, per target `Blocked`/`Lossless`/`WithChanges`, changes located by `StructurePath` and span) runs in
the analysis worker (`WorkerCommands.conversionAnalysis`, `ProgramAnalyzer.conversionStatusOf`, stale requests
dropped by `flatMapSwitch`). `EvaConversionController.target` gives each tab's status; tabs are disabled (greyed
out, clicks ignored) during every analysis, the first and each re-analysis (user, 2026-12-03; a commit caused by
pressing a tab, such as Snap's input written on blur, disables it until analysed, so that click is ignored), blocked ones keep their reason, ones with changes get `UiIcon.Warning` and the changes in their tooltip and
accessible description (`HtmlTabbedElement.Availability`, `EvaConversionTexts.availability`). The hover/focus
preparation is gone.

Done (2026-12-03): overloads of different numbers of parameters are distinct functions in the shared tree (calls bind
by their number of arguments); Python writes them as `name_<count>` with `ModuleMeta.overloads`, Snap as blocks of
their inputs ([overloads](../../docs/programming-conversions.md#overloads)). Overloads of as many parameters and
constructor overloads are unsupported parts named at their declaration on the Adjusted layer; a blocked tab and the
gutter name them. (S6 removed the exercise environment and display language from switches, so the analysis and a
switch convert alike.)

## 5. UML warnings for code that changes when converted

**Done (S3).** UML classes and members carry their `StructurePath`; `UncommittedMarks.diagramNotes` marks the entry
holding each reading change of the latest analysis (`UmlClassDiagram.entityOf`, replacing `entityAt`), and the gutter
notes come from the same analysis, mapped from the analysed to the shown lines.

## 6. `ProgrammingStateInternalRepresentation` for Java and Python

**Done (S1)**, with the refactors listed below. `ProgrammingStateInternalRepresentation(raw: RawProgram)`
is the Java and Python answer state: one module (text, `ModuleMeta` with Python's visibilities) and the dependencies;
its Parsed tree (`ParsedProgram`, `Pipelines.parse`, cached per text) and owners are derived. Converter 1
`ProgrammingStateConverter.readState` (`PipelineResult`; text trimmed, Python's empty block headers get `pass`, blank
text is the empty program, verbatim Java library classes become dependencies); converter 2 `ProgrammingStateConverter.read`
of its `raw`; converter 3 `ProgrammingStateInternalRepresentation.of` (writer, D2). Codec: `$type`
`InternalRepresentation` with the `RawProgram` (D1; pinned in `ProgrammingStateSerializationSpec`); answers written by
the DEPLOYED_FOR_GDP_DO_NOT_CHANGE version are read from their program text by `GdpDeployedData` (D5). Runtime code, editors (`FragmentSource.java`/`python`,
owners from `ProgramOwners`) and tests use the new state; classes are no longer hoisted (a nested class stays in its
function; a Python class defined twice reads as the last definition, as Python runs it).

Follow-ups (done):
- S4: `uncommitted` and its lens moved to the editor's local state. S5b: commits keep the text as written
  (`ProgramOwners.written`); only owners added or removed are joined anew (`joinedWritten`, Python's classes in
  definition order).
- Java loose code stays as typed (owner `Main`); the BlueJ export writes it as classes (`ProjectLayout.inClasses`).

Decided: D1 (persist the `RawProgram` text, read through the cached parse step; no zipped AST) and D2 (converter 3
writes text and parses it). Snap and BeExpression keep their states; `associatedLanguage` is Java or Python.

## Order of work (streams)

PRs (stacked, drafts): base `claude/relaxed-gates-hky99j` → `andre-dev` (greubela/edusquirrel-workbook#766);
S1 `claude/pipeline-s1-internal-representation` (#767) and S2 `claude/pipeline-s2-layered-diagnostics` (#768) into
the base; later streams get their own branch and PR into the base, which merges each finished stream.

- **S1 State (goal 6):** `ProgrammingStateInternalRepresentation` with its text codec and snapshot spec; legacy schemas
  read-only and converted via `ProgrammingStateConverter`; `fromRaw` and the three converters on the pipeline;
  derivations, graders, workbooks and editors' state views switched to the new state.
- **S2 Results (goal 2, parts of goal 1), done 2026-12-03 (see §2):** pattern ids per change, layer in `PipelineStepInfo`, ordered pattern lists per
  frontend, writing losses as step diagnostics, `ConversionResult` replaced by `PipelineResult`; one main detection.
- **S3 Analysis and tabs (goals 4, 5):** one draft analysis on the API (what reading applies, per definition, and what
  writing each target language reports), run off the UI thread and cached; tabs disabled until analysed, warning icon;
  UML notes from it.
- **S4 Editor (goal 3), after S1 — done:** local `Var[CodeComponentEditorState]` keyed by definition paths; automatic
  commits by size without rewrites, `forceCommit`; `uncommitted`, `CommittedAnswer`'s lens and TEMPORARY handling
  deleted; doc.
- **S6 Self-contained states (D6), after S1/S2:** remove `ProgrammingEnvironment`/`ProgrammingLibrary`/names and
  `inEnvironment`; graders, annotators, workbooks and the pipeline read dependencies from the state; library detection
  as a result instead of a text scan. Class diagrams draw the «library» boxes straight from the state's dependencies
  (no `KnownDependencies.providedIn(…, environment)` filter), whether or not the program parses; only the «unknown»
  box still comes from the analysis, as its own diagram input (not merged into the library boxes), so it renders in
  its own style and can show a pending state while the analysis runs.
  Status (branch `worktree-agent-abca834923e5dcd13`): done. Environments, names, `UnifyNames`, `SourceCalls`,
  `inEnvironment` and the environment parameters (graders, annotators, previews, Eva, worker analysis, editors) are
  gone; `Pipelines.rawToBe` binds library calls to the program's own dependencies; `ReadProgram.calledLibraries` and
  `ProgrammingStateConverter.calledLibraries` report called libraries; exercises give their starting answers their
  dependencies. Diagrams: `ExternalUmlClasses.libraries`/`unknown`, `UmlStructureSelector`'s `unknown` input
  (`.uml-unknown-classes`, faded and `aria-busy` while pending). Deviations: only the optional libraries (turtle,
  `fetchText`) are gated, console output (`System`) is a built-in; the Snap scene header now also stores the
  dependencies, so Snap XML is self-contained (the mini project names turtle); an unknown member of a library class
  (`System.out2`, `turtle.spin`) shows in its own «unknown» box beside the library box; `import turtle` alone is no
  called library. Python's flowchart gutter reads with the answer's dependencies (S5c: they decide what binding
  supports, so a library call's chart depends on them). `calledLibraries` is used by the project import, which reports libraries the answer does not provide.
- **S7 Green flags (addendum in USER_PROMPT.txt):** core first (in parallel with S4/S6): the program's main methods
  as `StructurePath`s from the pipeline (Java: every `static void main(String[])`, D7; Python: its entry function /
  the class `main` its module code starts), running a chosen main (`ProgramEntry` selecting that global script; the
  others are not run), and the run annotation (`ProgramTrace`) recording which main ran (persisted literal field,
  snapshot specs). Then UI after S4/S6: a green flag (own SVG, Snap-like) at the far right of each main method's row
  in the class diagram and in the editor's gutter on its line; clicking it force-commits and runs that main.
  - *Core done* (docs: `programming-conversions.md#main-methods`, `program-analysis-and-execution.md`). The UI calls:
    `ProgrammingStateConverter.mainEntries(state.raw)` → `Vector[MainEntry(path, module, span)]` in run order (flag
    per entry: diagram row by `path`, gutter line by `module` + `span.start`); on click, after the force commit,
    `feedback.getOrCalculateAnnotation(ProgramTraceFormat, force = true, AnnotationRequest.RunMain(entry.path))`
    (plain Run keeps `AnnotationRequest.OfAnswer`, the first main); the console may show `ProgramTrace.main`. Workers
    take `ProgramAnalysisRequest(state, main)`; `ProgrammingStateConverter.withEntry(raw, path)` is the
    selected BeExpression.
  - Open: none. *(Fixed.)* A first Java class overloading `main` (with further global scripts) lowers its start to an
    entry function `main1` that startup calls, so a chosen later main skips it (`EntryFunction.startingAt` removes the
    calls of `JavaToNeutral.firstStartNames`); a main's span starts at its signature, after Java's annotations
    (`JavaMethodDef.signature`) or Python's decorators (`PythonFunctionDef.signature`); `cleanedHistory` drops a
    stopped/failed run only for a completed one of the same answer, format and request (`AnnotationFormat.sameRequest`:
    the same main; deployed GdP runs compare by the start main they are given), and completion wins a time tie.
  - *UI part 1 done (class diagram):* `resources/icons/flag.svg` (`UiIcon.Flag`, keeps its green); the worker's
    `ProgramAnalysis.mains` (`ProgramAnalysis.mainsOf`, also the annotator's) reach `CodeComponentEditor` like the
    unknown boxes (`ProgramAnalyzer.latest`), and `UmlStructureSelector.MainFlags` ends each main's row in a flag
    (matched by `MainEntry.path`; tooltip `ClassDiagram-RunMain`). A click calls `EvaEditorContext.runMain`:
    `ProgramTraceSource.run(AnnotationRequest.RunMain(path))` (the output tab's Run passes `OfAnswer`; both commit
    first), and Eva shows the program output tab. The Eva class-diagram tab is the only class-diagram view.
    Tests: `UmlStructureSelectorSpec`, the Java/Python component editor specs, `ProgrammingExecutionPanelSpec`,
    `tools/dev/main-flags.browser.test.mjs` (end to end, Pyodide).
  - *UI part 2 done (gutter, after S4):* running from Run or a flag force-commits through S4's `requestCommit`. A flag
    sits in the run gutter on each main's first line (`CodeMirrorLineMarkers` gutter, flag first, of `data-line` buttons, clicks
    handled by `CodeMirrorEditor.mainRuns`; `CodeComponentEditor.printedFlags` maps the analysed text's
    `span.startLine` to the shown text through `UncommittedMarks.shownLines`; fragment editors localize them). Flags keep the last analysis's mains while drafts are unbalanced, stay enabled then (the diagram's
    entries are disabled individually, `UmlStructureSelector.editable`), and carry Run's warning
    (`EvaEditorContext.runWarning`). The output tab's status names the main a run started at (`ProgramTrace.main`,
    `ProgramExecution-StartedAt`). Tests: `PythonEditorSpec` (gutter, click → path), the Java/Python component editor
    specs (lines, shifts by drafts, fragment click, unbalanced drafts, warning), `main-flags.browser.test.mjs`.
- **S5 Clean-up (goal 1), after S1/S4:** Java entry point by the start-of-program rule (D7); text readers on the Parsed layer; delete the structure step
  (`vm/parsing/source` splitting, `StructuredProgramConversions`), `SourceTokens`, `detectedIn` re-tokenizing,
  `SnapCustomBlockMerge`; layers `private[conversion]` where possible.
  - *S5a done* (branch `claude/pipeline-s5-cleanup`): D7 (Java starts only at a static `main`; `mainEntries` and
    `ProgramEntryPoint` use `MoveMainMethodsToGlobalCode.starts`); the structure step, its tokens and
    `StructuredProgramConversions` deleted; core users on the Parsed layer (`ParsedProgram.classes` names unfinished
    Java owners, `SourceView` gives balance, trivia and code without comments through `CodeLexer`); Snap's reader in
    `conversion/snapcode`; step objects `private[vm]`; API trimmed (see §1); `docs/source-parsing.md` merged into
    `programming-conversions.md#reading-text-as-written`.
  - *S5b done* (branch `worktree-agent-a31a8ed49864a4ee1`): one way to find owners and definitions. `OwnerSources` is
    gone; `ProgramCommits`/`UncommittedChanges` read an owner's methods by `SourceView.definitions` (the
    `StructurePath.definitions` that `definitionPaths` names) and unreadable parts through `source`; owners and the
    ranges they are read from come from `ParsedProgram.classes` (`ProgramOwners`). `withOwners` puts edited owners back
    where they were read from (`ProgramOwners.written`), so commits keep blank lines, imports and Python's module code
    between classes as written; `joined` (Python's imports before classes, as class bodies may use them) is left for
    owners added or removed. `JavaInputLimits` moved to `conversion.javacode` and stays a character scan (the grammar
    lexes inline, so there is no token stream to reuse, and it must bound input before any grammar rule runs).
    The BlueJ export (`ProjectLayout.classes`) reads imports from the Parsed tree.
  - *S5b, after S7:* the fragment editors place fragments, line numbers, diagnostics, draft marks, notes and flags
    through where `ProgramOwners.written` writes each owner (`ProgramOwners.Written.at`/`offsetIn`, the one mapping;
    `CodeComponentEditorState.written`); the joined layout (`FragmentRange.preceding`, `UncommittedMarks`' joined marks,
    `UncommittedChanges.text`) is gone, and `UncommittedChanges` reads each owner's unreadable code and places it
    through its pieces.
  - *S5c done:* the layers are `private[conversion]` (see §1); the flowchart gutters, source warnings, Python feedback
    facts and `ProgramEntryPoint` read through converter members.
