# Parsing pipeline refactor — agreed design

Implemented; status and binding decisions in [GOALS.md](GOALS.md), which wins where this file differs. The layers
are refined in [LAYERED_PIPELINE.md](LAYERED_PIPELINE.md), the writers in [WRITE_PIPELINES.md](WRITE_PIPELINES.md);
the maintained description is [programming conversions](../../docs/programming-conversions.md).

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
- Identifier resolution unifies the spellings of libraries and built-ins across programming and human languages
  (`vorwärts` / `forward`, Java `trim` / Python `strip`); a program's own names keep their spelling (D6). Precedence:
  the program's own definitions, then its dependencies and intrinsics.

## Decisions (after modules 0–3)

- Migration: incremental replacement. Each new module replaces its part of the existing route
  (`SourceParsing` → `ParsedProgram` → `ParsedProgramBuilder`) and the old code is deleted as it goes; the core test
  suite guards behavior at every step.
- Java entry points: a pattern always moves every `static void main(String[])` body to global code, and the static
  fields and static methods of its class to global (module) scope. Several mains are several global scripts; running
  executes the first one found, and the run output starts with a yellow warning naming the mains found and the one
  executed; a green flag runs another one. The writer writes global code as `public class Main` (no inverters).
- While → counting for: every eligible while loop, in every language, becomes a counting loop (Python's
  `while i < n: … i += 1` then prints as `for i in range(…)`).
- Operators of the neutral layer are a closed enumeration; operators without a shared meaning (Python `is`, `@`,
  …) become unsupported constructs with a reason. Python's `in`/`not in` are membership (`CollectionOperation`), not operators.
- Saved data: superseded by GOALS.md D1 and D5 (no earlier formats are read besides the deployed GdP data).

## Superseded sections

The long-term state shape, the name dictionary (module 6), the post-pipeline TODO list and the editor-commit plan are
implemented or replaced: the state holds its `RawProgram` (D1), states carry their dependencies without a name
dictionary (D6), and editor commits are described in [drafts and commits](../../docs/code-component-editor-commits.md)
(D3, D4, D8).
