# Finishing the pipeline and editor refactor: decisions and status

The user's goals are in [USER_PROMPT.txt](USER_PROMPT.txt). This file is the only status; the other plan files
([DESIGN.md](DESIGN.md), [LAYERED_PIPELINE.md](LAYERED_PIPELINE.md), [WRITE_PIPELINES.md](WRITE_PIPELINES.md),
[EDITORS.md](EDITORS.md), [PORTING_PLAN.md](PORTING_PLAN.md)) keep design and decisions. The maintained description
is in `docs/` (linked below).

## Decisions (binding)

- D1 Persist text, not the AST: `ProgrammingStateTextBased`'s codec writes its `RawProgram` (module
  texts, dependencies) and reads it through the cached parse step.
- D2 Converter 3 for the internal representation writes text and parses it again; the AGENTS.md hard rule is amended
  for this state.
- D3 Automatic commits never commit a change whose reading applies a relevant replacement pattern (or makes a part
  unsupported); it stays a draft with a gutter warning. `forceCommit` commits it: Ctrl+S, the commit button, actions
  that need the committed program (language/mode switch, run, grading) and closing the editor (unmount, page hidden);
  their buttons warn while a forced commit would rewrite code.
- D4 Drafts are not saved across reloads (closed, user 2026-12-04); the commit button saves them.
- D5 The only earlier schema read is data written by the DEPLOYED_FOR_GDP_DO_NOT_CHANGE version (`GdpDeployedData`).
- D6 A state is self-contained: it carries its dependencies, and nothing else from the exercise defines its meaning
  (no environment, no name dictionary); library detection is a pipeline result (`calledLibraries`), never added
  implicitly.
- D7 A Java program starts only at a `static void main(String[])`.
- D8 Automatic commits split held-back drafts into parts (`DraftParts`), except program drafts, forced commits and
  methods whose signature changed; renames commit as a change of the whole owner.
- D9 The text is the state's central source of truth (user, 2026-12-05): a saved and reloaded text keeps nothing a side
  channel held, so `ModuleMeta` and Java's/Python's meta information are gone. Internal forms may exist where they save
  computing time or ease serialization, but they derive from the text, stay as close as possible to the language as
  written and add no information. What a target language cannot hold, its writer changes through explicit writing
  patterns (`WritingPattern`: id, English/German description, relevance, a `BeExpression => BeExpression` step) and
  warns about (overloads renamed, package-private members public, class visibility dropped in Python; printed values
  joined in Java; comments dropped in Snap); the change is not undone on the way back. Snap alone keeps
  `SnapStateMetaInformation` in its scene header, as Snap lacks too many concepts to lose them all.
- D10 State model (user, 2026-12-05; [STATE_MODEL.md](STATE_MODEL.md)): a `ProgrammingState` is `TextBased` (Java and
  Python modules with their dependencies), `SnapStructured`, `BeExpression` or `PseudoProgrammingState`; everything
  else (raw text and modules, deployed GdP answers, the code component editor's state) is a
  `ConvertibleToProgrammingState`, converted by pipeline steps only. Pseudo states hold GdP answers and TEMPORARY editor
  states only (D4 amended: drafts left after a forced commit survive a reload as such a TEMPORARY answer); Eva asks
  before converting one, a deployed answer converts only on Convert or a save. Libraries are written by name, custom
  ones in full. A text-based state may mix languages: an editor shows its language's modules and asks about each other
  module («Convert and display», a MINOR change through `convertModule`; «Show in original language», Eva's tab switch
  with the module selected; «Cancel» where Eva has no such tab). Editors receive an `EditorMode` (`Standalone` or
  `InExercise`, with the owner's `switchLanguageCallback` per language) at construction.
- Working rule: callers consolidate on `ProgrammingStateConverter` (extended only with small, reused members) and
  layers stay separate (add a layer or data structure rather than duplicate).

## Status (2026-12-04): all six goals done

1. One pipeline, atomic cached steps, small API: layers Raw → Parsed → Normalized → Adjusted → Language independent →
   BeExpression, `private[conversion]` behind `ProgrammingStateConverter`
   ([programming conversions](../../docs/programming-conversions.md), [pipeline overview](../../docs/programming-pipeline-overview.html)).
2. Explicit patterns, results per step: `PipelineResult` with `AppliedPattern(id, relevant)` diagnostics per layer
   ([applied patterns](../../docs/programming-conversions.md#applied-patterns-and-diagnostics)).
3. Editor state and timed commits: `CodeComponentEditorState`, automatic and forced commits, draft marks, rewrites held
   back ([drafts and commits](../../docs/code-component-editor-commits.md)).
4. Language tabs disabled until analysed, warning icon when lossy: `conversionAnalysis` in the worker
   ([Eva](../../docs/eva-editor-programming-state.md#state-and-conversion)).
5. UML warnings on changed code: `UmlClassDiagram.entityOf` with the analysis's `StructurePath`s.
6. `ProgrammingStateTextBased` for Java and Python, deployed GdP answers read from their text
   ([text is the state](../../docs/programming-conversions.md#text-is-the-state),
   [deployed GdP data](../../docs/state-and-serialization.md#data-written-by-the-deployed_for_gdp_do_not_change-version)).

Also done: green flags per main method ([main methods](../../docs/programming-conversions.md#main-methods),
[run state](../../docs/program-analysis-and-execution.md#run-state)); `.jsh`, unused-code modules, project import
([project formats](../../docs/programming-project-formats.md)); set algebra, bitwise operators, inline printing, Turtle
and System as intrinsic themes, built-ins as gutter information, redeclared-local warnings
([libraries and built-ins](../../docs/programming-conversions.md#libraries-and-built-ins)); Python definition order;
mode and selection following commits, Ctrl/Cmd+click navigation
([structure editors](../../docs/eva-editor-programming-state.md#structure-editors)).

## Kept on purpose

- Text scans that need no tree: layout rules and metrics (line lengths, blank and comment lines), `PromptTemplates`'
  LLM observations, test-code call names in `FunctionNameChecker`, LLM-output checks in `QualityGate`,
  `PythonModuleText.splitImports` (the Python writer's leading imports) and `JavaInputLimits` (bounds input before any
  grammar rule runs). In `PythonSourceFacts`, parts the grammar keeps as text (decorators, type hints, f-string fields,
  unreadable lines) count their identifiers as uses. Revisit only if a rule needs the tree.
- Snap's block catalog (`SnapTurtleCatalog`: palette, input kinds, Python names of blocks) stays its own table; Snap
  reading lowers blocks to the catalog's Python names, which the binder reads as aliases.
- `readingPatterns` and `writingPatterns` have no caller outside `vm/conversion` (the pattern catalogue for the docs and
  specs).

## Open (2026-12-05, multi-module work)

- Per-module reading after the parse step: parsing is per module and cached; normalizing, adjusting and lowering read a
  language's modules together, as Java's and Python's own patterns and lowering use program-wide facts (start numbering
  `main`, `main2`, …, `MoveMainMethodsToGlobalCode`, `JavaProgramFacts`: static members, global fields, library classes;
  Python's imports between its own modules). Making each module its own neutral part, so that several modules of one
  language behave exactly like modules of different languages, needs these decisions moved to binding (a redesign of
  `JavaToNeutral`/`PythonToNeutral`); not done, to keep behaviour and the Java frontend's pattern files untouched.
- Structure editors of several modules (done: one module at a time, union diagram, class modules, renames following the
  path, merging for Program mode). Open: located warnings (`SourceWarning` has no module, so a program of several
  modules shows none; main flags carry their module), a Python program of several modules runs as its written
  conversion rather than as written, the module code of Python modules other than the first one holding module code is
  reached through Program mode only, and a class several modules define is drawn and edited from the first.

## Maybe in the future

- `d.get(k)` without a default: its missing value `None` has no shared form yet.
