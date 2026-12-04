# Parsing pipeline refactor — agreed design

Status: reading routes and writers done (layered as in [LAYERED_PIPELINE.md](LAYERED_PIPELINE.md)); plan step 4 (one
parser per language) done in S5: the token-level structure step is deleted and every reader uses the Parsed layer. The
remaining work and the user's goals of 2026-12-03 are tracked in [GOALS.md](GOALS.md), which supersedes "Long-term
state shape" and "Editor commits" below. Superseded parts are marked *(superseded)*: the environment and name
dictionary (GOALS.md D6) and `SourceParsing` as the outer interface (`ProgrammingStateConverter` is the only one).
Base branch: `andre-dev`.

Done: `AsyncDataCache` is configured (`CacheFunction`, `CacheLoggingConfig`) instead of subclassed and answers
synchronous functions with `tryLoadingSync`; `vm/conversion/layer` holds `SyncPipeline`/`AsyncPipeline` with
`syncFromFunction`, `asyncFromFunction`, composition, `cached`/`cachedBy` (a key cheaper than the input) and step
results with diagnostics. The worker runs analyses and conversions (`WorkerCommands`, `WorkbookWorker`).

## Goal

An explicit pipeline of reusable steps from raw text to `BeExpression` (and later back). The golden rule: exactly one
implementation per *atomic* step, as few atomic steps as possible; every other route is a composition (no raw Java →
raw Python pipeline). The aim is a smaller code base with consistent behavior, not processing speed.

## Pipeline abstraction

- Two kinds: `SyncPipeline[I, O]` and `AsyncPipeline[I, O]`. Sync then sync stays sync; any async part makes the
  composition async. Constructors in the companion: `syncFromFunction`, `asyncFromFunction`, and a constructor that
  refers to a Web Worker. Whether a step uses `Future { … }` or a worker is decided per step. Note: in Scala.js
  `Future { … }` runs later on the same thread; only a worker keeps the UI responsive.
- Every step has a stable id (literal, also the worker registry name) and a description `LanguageMap[HumanLanguage]`.
- Step output carries diagnostics instead of throwing, as a sealed result: `Succeeded(output, warnings)` or
  `Failed(error, warnings)`. Unfinished code succeeds, with placeholders and warnings.
- Warnings are grouped by a typed step id (a stable literal, also the worker registry name), in step order, so the UI
  can show them per step. Warnings and errors are translatable and located (`SourceSpan` + module id) where possible,
  so the editor can mark them.
- A result carries a key of its input (not the input itself) to recognize results of outdated input; a worker does
  not send large inputs such as Snap projects back.
- Caching: atomic steps opt in to an `AsyncDataCache` (`step.cached(capacity)`). A sync step reads the cache first and
  informs it about computed results; `toAsync` shares that cache. Compositions do not cache again. Case classes do not
  cache `hashCode`: cached keys are text, or AST roots that cache their hash (`override lazy val hashCode`).
- Call frequency: editors run expensive pipelines only after a short pause in typing (Airstream `debounce` on the
  answer signal, in the client; core stays free of Airstream). Cheap sync steps may run on every change. Saving,
  submitting and grading use the current state at once. Callers still keep only the latest result (`flatMapSwitch`),
  as a slow result can overlap the next debounced input.

## Layers

```
RawProgram (ordered class texts / script texts / unused scripts, dependencies, meta information)
 → per language, one tolerant parser   sealed JavaAst / PyAst / SnapAst   (spans, no copied text; recovers per member)
 → per language, one lowering          sealed NeutralAst                  (successor of ParsedProgram, strongly typed)
 → shared: patterns, identifier resolution, intrinsics, binding (definitions first, then bodies) → BeExpression
```

- `GenericAstElement` is a read-only view (children, definition, span) for tools such as UML or outlines; no
  transformation matches on it. Matches are over one sealed type, so the compiler checks exhaustiveness.
- Positions: `SourceSpan` (UTF-16 offsets) plus module id; the text is kept once at the root.
- Edits happen on `RawProgram` text (replace the span of a definition); the pipeline re-derives, unchanged classes
  come from the cache. One edit path.
- Snap joins the neutral layer and the shared binder, replacing its separate parser and type inference.

## Patterns

- Named transformations, each tested on its own. Their results are the normalized form that writers write, so writing
  needs no inverters ([WRITE_PIPELINES.md](WRITE_PIPELINES.md)).
- Defined on the scope owner they need: e.g. while → counting for is a pattern on a function body, so all uses of the
  counter are visible; a counter not defined in that function is not eligible.
- Language-specific patterns (Java `main` → startup code, Python main guard) on the language AST; shared ones
  (counting loops, compound assignment) on `NeutralAst`. One bottom-up rewrite pass, explicit order per pipeline.
- Writing goes BeExpression → per-language converter (types decided there) → normalized text, the form the patterns
  produce; round trips compare normalized programs (see [WRITE_PIPELINES.md](WRITE_PIPELINES.md)).

## Dependencies, intrinsics, identifiers

- `BeDependency` stays persisted data; behavior (export code, intrinsics) lives in a registry keyed by dependency.
- Identifier resolution deliberately unifies spellings across programming and human languages (`vorwärts` /
  `forward`, Java `trim` / Python `strip`), so students and teachers can switch languages. Precedence: the program's
  own definitions, then its available dependencies and intrinsics; keep the maps small to avoid collisions.

## Plan

1. Pipeline, step ids, output/diagnostics types, cached and async/worker wrappers.
2. Typed `NeutralAst` replacing `ParsedProgram`.
3. Existing lowerings as named patterns with inverses and tests.
4. One tolerant parser per language (merging the structure step and the grammar). Done (S5): the frontends' parse
   steps read any text, keeping unreadable parts as unparsable nodes; the token-level structure step and
   `StructuredProgramConversions` are deleted, and editors, analyses, UML, export and gutters read the Parsed layer.
5. Snap lowered into `NeutralAst` (done: `pipeline/snapcode`, `Pipelines.snapReading`; Snap's variable typing
   stays a Snap step before binding).
6. Writers of the normalized form ([WRITE_PIPELINES.md](WRITE_PIPELINES.md)).

*(Superseded: `ProgrammingStateConverter` is the only outer interface; `SourceParsing` is Snap's internal reader.)*
Keep `SourceParsing` / `ProgrammingStateDerivations` as the outer interface during the migration and the round-trip
specs green after each step. Remove `CppParser`, `BeExpressionToLispString`, `TopLevelSplitter`, `PerReading` and
`LegacyPayload` on the way.

## Decisions (after modules 0–3)

- Migration: incremental replacement. Each new module replaces its part of the existing route
  (`SourceParsing` → `ParsedProgram` → `ParsedProgramBuilder`) and the old code is deleted as it goes; the core test
  suite guards behavior at every step.
- Java entry points: a pattern always moves every `static void main(String[])` body to global code, and the static
  fields and static methods of its class to global (module) scope. Several mains are several global scripts; running
  executes the first one found, and the run output starts with a yellow warning naming the mains found and the one
  executed. Editors need not support several mains. `mainIsModule` is dropped from the Java meta information.
  The inverter rebuilds `class Main` (`Main2`, … for further entry classes).
- While → counting for: every eligible while loop, in every language, becomes a counting loop (Python's
  `while i < n: … i += 1` then prints as `for i in range(…)`).
- Operators of the neutral layer are a closed enumeration; operators without a shared meaning (Python `is`, `@`,
  …) become unsupported constructs with a reason. Python's `in`/`not in` are membership (`CollectionOperation`), not operators.
- Saved data (real user data exists now): states keep being readable. `ProgrammingState`'s reader tries the current
  format first; if that fails, it reads the earlier format as JSON, turns it into its full program text (a
  `RawProgram`) and reads that again with the current parsers, keeping its libraries. The readers of earlier formats
  stay; states are always written in the current format.

## Long-term state shape (proposed, not scheduled)

`ProgrammingStateJava(program: Program[JavaAstElement], uncommittedChanges: Map[PositionInJavaProgram, String],
metaInformation: JavaStateMetaInformation)` with a pure `commitChanges` returning the state with the changes applied and
read again. Agreed: the state persists the program's text (`RawProgram`) and derives the tree through the cached parse
step, so saved data does not depend on the tree's shape; uncommitted changes are keyed by definition path (e.g.
`[class Main, function draw]`) rather than by offset, which shifts when other changes commit. Uncommitted changes do not take
part in conversion and grading: such a state is pushed as TEMPORARY to the interaction state, and almost no hooks act
on TEMPORARY states unless they ask for them; most act on the last non-temporary one.
- Packages: the pipeline's language code may live under `vm/pipeline` or `vm/conversion`, as long as each package has one
  concern (no Java and Python syntax trees in one package).
- Python's source normalization (tabs, dedenting, line endings mapped back to original offsets; today in
  `PythonSourceText` and `PreparedProgramSource`) should become a pipeline step too.
- Module 5: one registry of intrinsics. Language built-ins (printing, `len`/`size()`, `append`/`add`, `**`/`Math.pow`,
  `abs`, conversions, …) become an always-available core dependency with intrinsics, like any library; the binder's
  special cases (Java `length`/`size`, Python `len`, list methods by language) leave it.
- *(Superseded by GOALS.md D6: no environment or name dictionary; states carry their dependencies.)* Module 6: the
  program's own names are unified through an optional name dictionary, `ProgrammingEnvironment.names:
  Seq[BeEntityName]` (each entry with its spellings per human language; the environment is the configuration every
  programming exercise shares and the one parsing reads); names without an entry keep their spelling. Library, intrinsic and
  built-in names are always unified.

## TODO after the pipeline

- Done: Eva converts in the page's language (`EvaConversionController`), and Snap shows dictionary names in it
  (`SnapSpelling`; lookups stay keyed by the universal spelling).
- Writers spell built-ins through the intrinsic registry and write canonical layout (W2, W3 of the write plan).
- Sets and dicts: done (`SetType`/`DictType`, `SetFunctionality`/`DictFunctionality`, interpreter, `SetIntrinsics`/
  `DictIntrinsics`, Python's `in` as `CollectionOperation(Contains)`, old printers; see
  [programming conversions](../../docs/programming-conversions.md#sets-and-dictionaries)). Snap: unsupported (writing
  fails with a reason). Also done: the writers, loops over collections (`BeForEach`, also Snap's `for each` over
  lists), `del d[k]`, copies of computed collections (`ListFrom`/`SetFrom`/`DictFrom`), and negative indices decided by
  the binder (`NeutralExpression.Index.fromEnd`), so `d[-1]` keeps its key, and set algebra (union, intersection,
  difference as an assignment's value, written in Java as a copy and `addAll`/`retainAll`/`removeAll`; in-place forms;
  `containsAll`; no symmetric difference). Remaining: `d.get(k)` without a default (no shared missing value).
- Done: Turtle and System (`print`, `print_to_err`) as intrinsic themes (`TurtleIntrinsics`, `SystemIntrinsics`):
  spelled per language (Snap's blocks included) and read by the binder by name through `IntrinsicSpellings.named`
  (scope shadowing and missing libraries keep that in the binder); `TurtleFunctionality` keeps the runtime.

## Editor commits (agreed; after the reading and writing pipelines are finished)

Order of work: finish all reading and writing pipelines first, then rework the editors with this behavior.

- **Drafts and sizes.** Drafts are keyed by definition path (`[class Main, function draw]`, plus the parameter list for
  overloads) and committed by size: `EASY < UNREADABLE`. `IMPOSSIBLE` keeps a draft uncommitted: with the tolerant
  parser every text parses, so it means the new text changes the reading of text outside the definition's span (an
  unclosed brace, string or comment swallowing what follows), checked by reading the module again. Moving a commit to
  the parent definition (a definition added next to the edited one) is a redirection, not a size.
- **Replacement warnings, not a size.** Whether a change makes a pattern apply later (a `while` that becomes a counting
  loop) does not block or delay committing: the state keeps the student's text, and the patterns only matter when
  switching editors or languages. Each update computes these as annotations ("switching to this editor applies
  replacements"), from the patterns' `ReplacementInfo` traced back to definitions (origins on the neutral layer); the
  gutter shows them as warnings, and the UML diagram may as well.
- **Granularity.** Commits split only at whole definitions and whole statements, never below, so no program nobody
  wrote runs.
- **Timing.** A `Var[EditorState]` holds the drafts on every keystroke and pushes them to the central state as
  TEMPORARY. Airstream's `debounce` (about a second without typing) triggers committing what is `EASY`: all of it is a
  MAJOR commit, a part of it MINOR. Switching language, running and saving commit everything up to `UNREADABLE`.
  Partial (MINOR) commits start program runs, as MINOR changes do today (`RUN_ON_AT_LEAST_MINOR`).
