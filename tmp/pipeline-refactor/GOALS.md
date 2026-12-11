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
- D3 (amended by the user, 2026-12-05) A commit stores the text as typed and changes nothing, so automatic commits take
  `Easy` drafts whatever reading them changes, and the commit button never warns. The rule: the gutter warns where
  something could change later; a button warns when its action changes it (a language tab converting, Run converting to
  Python). `forceCommit` (Ctrl+S, the commit button, language/mode switch, run, grading, unmount, page hidden) commits
  up to unreadable drafts.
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
  patterns (`WritingPattern`: id, English/German description, relevance; a `WritingRewrite` changes the tree as its
  own step, a change made while writing is reported by the writer's step) and warns about (listed in [writing patterns](../../docs/programming-conversions.md#writing-patterns)); the change is not undone on the way back. Snap alone keeps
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
- D11 Formatting (user, 2026-12-11) is an edit of a module's text, not a converter: only the whitespace between tokens
  changes, laid out from the Parsed tree in the style the writers use (`LayoutStyle`); it fails rather than change
  tokens, comments or the program read. Editors format on Ctrl+Shift+I, without a button for now.
- D12 Completion (user, 2026-12-11) offers the members of a receiver's declared type, read from the program as
  written (declarations, library stubs, the binder's built-in method tables); a receiver whose type is not declared
  offers nothing rather than a guess. It is a view, not a converter.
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
- Java's local scopes (2026-12-11, user: "Java scoping rules existed twice"): the rules (JLS 6.3) are written once in
  `JavaLocals` and read by two walks, its own over the Parsed tree (redeclared locals, completion) and the lowering's
  `JavaToNeutral.Scope` over the Adjusted tree, which lowers as it walks (it synthesizes statements, and adds its own
  policies: loose code's variables seen by its methods as in JShell, locals hiding module fields unsupported), so it
  cannot look its locals up from a walk done before.
- `readingPatterns` and `writingPatterns` have no caller outside `vm/conversion` (the pattern catalogue for the docs and
  specs).

## Per-module reading (2026-12-05, user: "per-module as long as possible, whole-program once inter-module dependencies are resolved; Java may call Python and vice versa")

Analysis of each step between parse and bind (M: module-local, W: needs facts of other modules):

| Step | | Why |
| --- | --- | --- |
| `java-normalize`, `java-lift-nested-methods` | M | rewrite one compilation unit |
| `java-move-main-methods-to-global-code` | W (references) | which classes move is the module's own; `Main.x` written in another module loses its qualifier too: needs the names of all modules' classes with a start |
| `java-text-comparisons-to-operators` | M | |
| `java-adjust-unsupported` | W (loose methods) | overloads within a class or script are local; methods outside classes (`.jsh`) of all modules share one namespace |
| `java-lowering` | W | division and remainder need operand widths of other classes' fields and methods' results, `hiding` and `isClass` need global fields and class names of all modules (`JavaProgramFacts`) |
| joining Java | W | starts numbered `main`/`main1`/`main2` across modules, the global scripts' shared namespace, the unused code in the first script, loose code as the entry function |
| `python-normalize`, `python-remove-main-guard`, `python-print-to-error-stream`, `python-adjust-unsupported` | M | |
| `python-lowering` | W | own callables hide built-ins, imports between own modules, loop counters read in other modules, module variables assigned elsewhere, class attributes read as `Owner.name` in any module |
| joining Python, `python-member-visibility`, `intrinsics-read-*` | W | unused code before the program's start, `_name` renamed in every module, built-ins hidden by any module's definitions |
| `neutral-merge`, neutral patterns, `bind` | W | across languages: calls bound in one context |

Done: `TextFrontend.local` (M steps) runs and is kept per module (`TextReading.local`); `TextFrontend.resolving` is the
whole-program stage: the W steps still run per module, each with what the modules summarize (`JavaFrontend.inProgram`,
`PythonFrontend.inProgram`; kept per module text and those facts, so a body edit reruns only its module, a changed
declaration reruns every module's lowering), then `java-join-modules`/`python-join-modules` join the parts (main numbering
from the per-module script parts, not by lowering all modules jointly). Calls across languages resolve in binding; the
merge reads a language part of definitions only first, so a Java `main` may call a Python function defined by a later
module (`CrossLanguageCallsSpec`: VM, CPython as Pyodide runs it, written as one Java or Python module).

Remaining: loose Java code (`.jsh`) of several modules is lowered per module (a local declared in one `.jsh` is no longer
known to the next one's lowering); `Owner.name` reads that decide a Python class attribute's staticness and the built-in
hiding of `intrinsics-read-*` look at the language's own modules only, not at other languages'; the interpreter runs
no object operations, so object programs across languages are checked as Python only. Done: a `.jsh` module stays a
text module (`Pipelines.textKinds`, not read alone by converter 1); the structure editors own its loose
statements as module code (`SourceKind.holdsModuleCode`, the box `Main`).

## Step consolidation (2026-12-05, user: "consolidate different pipeline steps (re-use atomic steps wherever possible)")

One composition per job: `ProgramParser.program` (Java's and Python's parse steps), `Pipelines.bound` (shared
patterns and `bind` after the merge and after Snap's lowering), `StateConversion.rewritten` (reading, then writing),
`WritingSteps.module` (a program as one Java or Python module), `ModuleConversion` (convert and merge modules, one
placing helper), `ProjectLayout.packing`, `MainEntry.starting`, `ModuleIdPathBased.directory`/`fileStem`. Step and
pattern ids are unchanged (none is persisted; specs and the overview name them). Left as they are: the two frontends'
`inProgram` (same shape, different facts and stages; a shared combinator would not be clearer), the merge's
definitions-only order on `BeExpression` beside the language parts' on the neutral layer (different granularity),
`AtomarModules` reading a module unmasked through the parser's module step (the frontend's Python parse masks library
code), the binder's own Java/Python fragment choice for messages.

## Open (2026-12-05, multi-module work)

- Structure editors of several modules (done: one module at a time, union diagram, class modules, renames following the
  path; Function, Class and UML modes, no merged view; one box per module holding module code). Open: located warnings (`SourceWarning` has no module, so a program of several
  modules shows none; main flags carry their module), a Python program of several modules runs as its written
  conversion rather than as written, a class several modules define is drawn and edited from the first, and so is the
  box `Main` of two Java modules with classless loose code.

## Maybe in the future

- `d.get(k)` without a default: its missing value `None` has no shared form yet.
