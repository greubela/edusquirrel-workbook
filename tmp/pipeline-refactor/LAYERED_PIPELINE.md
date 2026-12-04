# Layered pipeline with typed layers — proposal

Status: **implemented** (see the per-section status lines). It refines the layers of [DESIGN.md](DESIGN.md) and the
writers of [WRITE_PIPELINES.md](WRITE_PIPELINES.md); where they differ, this file applies. Open work: [GOALS.md](GOALS.md).

Two decisions shape everything else:

1. **What a layer depends on decides its cache key and the point where modules merge.** Parsed and Normalized
   depend on one module's text only; Adjusted also on the environment (libraries, intrinsics); Language Independent
   and BeExpression on the whole program (names and calls cross modules). Modules are therefore processed one by one
   up to the language-independent layer and merged there — the first layer whose node type all languages share, which
   is what mixed-language projects need.
2. **Raw knows modules, not roles.** A `.py` file holds classes and global code, so the split into class definitions,
   global code and unused code needs an AST. `Program[T]` holds that split from Parsed on; `RawProgram` has modules
   only.

## Part A — Raw data, project formats and the public API

### A.1 One format type for reading, writing and mixed projects

```scala
package it.evadid.vm.conversion.project

/** The grammar entry point a module's text is read with. Persisted literal names, never class names. */
enum SourceKind(val language: ProgrammingLanguage, val extension: String, val persistedName: String) {
  case JavaCompilationUnit extends SourceKind(Java,   "java", "java-compilation-unit") // package, imports, classes
  case JavaStatements      extends SourceKind(Java,   "jsh",  "java-statements")       // loose code = global code (.jsh)
  case PythonModule        extends SourceKind(Python, "py",   "python-module")
  case SnapProject         extends SourceKind(Snap,   "xml",  "snap-project")
}

/** How one module's content is stored. */
enum ModuleEncoding(val persistedName: String) {
  case Source    extends ModuleEncoding("source")    // the plain language text
  case Annotated extends ModuleEncoding("annotated") // JSON envelope: kind, text, module meta (.evajava, .evapy, .evasnap)
}

final case class ModuleFormat(kind: SourceKind, encoding: ModuleEncoding) {
  def fileExtension: String = encoding match {
    case ModuleEncoding.Source    => kind.extension
    case ModuleEncoding.Annotated => if kind == SourceKind.SnapProject then "evasnap" else "eva" + kind.extension
  }
}

/** The single type for every project read and write. */
enum ProgrammingProjectFormat {
  /** Read: the bytes are one module of this format. Write: the whole program as one such module
    * (Java: global code in a generated entry class).
    */
  case SingleFile(module: ModuleFormat)
  /** A zip. Read: each entry classified by the archive's manifest, else by its extension.
    * Write: modules laid out by `layout`, plus a manifest.
    */
  case Archive(layout: ArchiveLayout)
}

final case class ArchiveLayout(
    classes: ModuleFormat,                     // default format of a class module
    classOverrides: Map[BeEntityName, ModuleFormat], // per class, e.g. Turtle as .py and the rest as .java
    globalCode: ModuleFormat,
    unusedCode: Option[ModuleFormat],          // None: unused code is not written (with a warning)
    splitting: ModuleSplitting
)
enum ModuleSplitting { case OneModulePerClass, OneModulePerPart }

object ProgrammingProjectFormat {
  /** The format a file name implies (.zip → Archive with the default layout, .py → SingleFile(PythonModule), …). */
  def forFileName(name: String): Option[ProgrammingProjectFormat]
}
```

| Use | How the one type covers it |
| --- | --- |
| Bytes → program | `SingleFile(kind)` names the grammar entry point, which content cannot always tell (Java statements vs. compilation unit). Archives describe themselves (manifest). |
| Program → bytes | `SingleFile` gives one module; `Archive(layout)` one module per class or per part, with a language per role and per class. |
| Mixed-language reading | An archive with mixed entries, or `RawProgram.merge` of separately read files. Each module carries its `ModuleFormat`; the program has no single language. |

The archive manifest (`project.json`: each entry's path, `ModuleFormat` and module meta, the program's dependencies)
is a persisted format: explicit literals, a snapshot spec, no earlier readers.

`Annotated` is Raw text plus the meta information the text cannot express (Snap variable types and places, custom
block signatures). It is **not** a serialized AST: a persisted AST would tie stored files to node types, so every AST
change would remove saved data.

### A.2 Layer 0: Raw

```scala
/** A module's stable identity: its archive path, or a derived name for single files. Not its role. */
final case class ModuleId(path: String)

final case class RawModule(id: ModuleId, format: ModuleFormat, text: String, meta: ModuleMeta)

/** Layer 0: a program as module texts, possibly in several languages. States hold it, edits change it, and every
  * other layer is derived from it.
  */
final case class RawProgram(modules: Vector[RawModule], dependencies: Set[BeDependency]) {
  def module(id: ModuleId): Option[RawModule]
  def withModule(module: RawModule): RawProgram                  // replace by id or append
  def merge(other: RawProgram): Either[ProjectError, RawProgram] // exact duplicates dropped; same id, different text → error
  def languages: Set[ProgrammingLanguage] = modules.map(_.format.kind.language).toSet
}

/** Lossless bytes ↔ Raw. Language-independent; parses nothing. */
private[conversion] object ProjectCodec {
  def readProject(bytes: Array[Byte], format: ProgrammingProjectFormat)(using ExecutionContext): Future[Either[ProjectError, RawProgram]]
  def write(raw: RawProgram, format: ProgrammingProjectFormat): Array[Byte] // packs only; layout is the writer's job (B.4)
}
```

Layer 0 rules: source bytes are preserved exactly; annotated JSON and ZIP containers are canonicalized without losing
program text, module metadata or dependencies. No tokenizing or parsing; `ModuleId` keys caches, diagnostics and edits.
Malformed archives or envelopes are rejected at this storage boundary. Reads are asynchronous so browsers can use native
`DecompressionStream` for standard ZIP DEFLATE, while JVM reads use the standard inflater. Writes stay synchronous.
See [project formats](../../docs/programming-project-formats.md).

### A.3 Public API: the only external entry point

```scala
package it.evadid.vm.conversion

object ProgrammingStateConverter {
  // Layer 0 I/O
  def readProject(bytes: Array[Byte], format: ProgrammingProjectFormat)(using ExecutionContext): Future[Either[ProjectError, RawProgram]]
  def readText(text: String, kind: SourceKind): RawProgram
  def writeProject(raw: RawProgram, format: ProgrammingProjectFormat): Array[Byte]

  // Reading: Raw → BeExpression (cached, merges mixed languages)
  def toBeExpression(raw: RawProgram, env: ProgrammingEnvironment): PipelineResult[BeProgram]
  def toBeExpressionAsync(raw: RawProgram, env: ProgrammingEnvironment): Future[PipelineResult[BeProgram]]

  // Writing: BeExpression → Raw → bytes
  def toRaw(program: BeProgram, format: ProgrammingProjectFormat, human: HumanLanguage): PipelineResult[RawProgram]
  def toBytes(program: BeProgram, format: ProgrammingProjectFormat, human: HumanLanguage): PipelineResult[Array[Byte]]

  // Read-only views of fixed layers; no tree types are exposed
  def declarations(raw: RawProgram, env: ProgrammingEnvironment): PipelineResult[ProgramDeclarations] // Adjusted
  def comparable(raw: RawProgram): PipelineResult[LayoutFreeProgram]                                   // Normalized
  def diagnostics(raw: RawProgram, env: ProgrammingEnvironment): Vector[StepDiagnostics]
}
```

- Public: this object, `project/` (formats, `RawProgram`), result and view types. Layers, steps, patterns and node
  families are `private[conversion]`, so callers cannot reach uncached steps, skip layers or duplicate dispatch.
- Results are `PipelineResult`; diagnostics are located by `(ModuleId, SourceSpan)` (`PipelineLocation.module`
  becomes a `ModuleId`).
- Caching lives behind the API: one `AsyncDataCache` per layer with the keys of B.3, so editing one class re-reads
  only that module.

Status: reading and views done in `ProgrammingStateConverter`: `toBeExpression` / `toBeExpressionAsync` (kept per
program and environment), `comparable`, `declarations` (as written, from Parsed; programs of Java or of Python modules)
and `diagnostics`; `fragment`, `written`, `toSnapDocument` and `readSnap` for the states, renderers and the client.
Callers outside `vm` use only this object; `Pipelines` (formerly `ControllerPipelines`) and the layers are
`private[conversion]` (B.6, S5c).

The hard conversion rule becomes: bytes ↔ Raw — one language-independent codec; Raw → Be — one frontend per
language, merged at the language-independent layer; Be → Raw — one writer per language. States hold a `RawProgram`
plus derivations. `Program.associatedLanguage` goes away: modules carry their language, nodes their language family.

## Part B — Pipeline with typed layers

### B.1 Layers and responsibilities

| # | Layer | Type | Responsible for | Invariant | Depends on | Read by |
| --- | --- | --- | --- | --- | --- | --- |
| 0 | Raw | `RawProgram` | I/O, storage, edits, cache identity | lossless; nothing parsed | — | states, editors, I/O |
| 1 | Parsed | `Program[L.Node[Parsed]]` | the language's full grammar; exact spans; comments; unreadable text kept as `Unparsable`; split into classes / global / unused code | every character belongs to a node; nothing dropped | module text | highlighting, error markers |
| 2 | Normalized | `Program[L.Node[Normalized]]` | canonical form with unchanged behavior: `x += 1` → `x = x + 1`, `i++`, Java `main` → global code (Java keeps `equals` for text) | sugar nodes cannot occur (types); no environment input | module text | layout-free comparison, writers' target form |
| 3 | Adjusted | `Program[L.Node[Adjusted]]` | intrinsics and library calls resolved; library definitions recognized; dependencies detected; anything `BeExpression` cannot represent → `Unsupported(reason)` | only representable nodes plus `Unsupported` and `Intrinsic` | module text + environment | UML, class/method/type lookups (`Declarations`) |
| 4 | Language Independent | `NeutralProgram` | one node family for all languages; **modules merged**; names canonicalized via `BeEntity` (`UnifyNames`); consistent definitions | no language syntax; one program | all modules + environment | binding |
| 5 | BeExpression | `BeProgram` | fully typed and bound; the single source of truth | survives every writer's round trip | whole program + environment | interpreter, execution, graders, writers |

Not at a layer: no rewrites at Parsed; no environment lookups or removal of unsupported nodes at Normalized; no
cross-module renaming at Adjusted; no language syntax at Language Independent; writers go from `BeExpression` to Raw
only, never through intermediate layers.

### B.2 Types

Phase-indexed node families (GADTs) make a layer's legal nodes part of its type. Verified on Scala 3.10.0 with
`-Werror`: building a Parsed-only node as `JavaStmt[Normalized]` is a type error, and matches on `JavaStmt[Normalized]`
are exhaustive without Parsed-only cases but still warn about missing legal ones. Recursive union aliases
(`ParsedEl | Injected[ParsedEl, NormalizedEl]`) are rejected as cyclic, and wrapper hierarchies cannot type nested
replacements; neither is used.

```scala
package it.evadid.vm.conversion.layer

object Phase { sealed trait Parsed; sealed trait Normalized; sealed trait Adjusted }
type UpToNormalized = Phase.Parsed | Phase.Normalized

// Example family (per language):
enum JavaStmt[P] {
  case Assign(name: String, value: JavaExpr[P], origin: Origin)                       extends JavaStmt[P]            // all phases
  case CompoundAssign(name: String, op: String, value: JavaExpr[Phase.Parsed], origin: Origin)
                                                                                      extends JavaStmt[Phase.Parsed] // removed by normalize
  case Foo[Q <: UpToNormalized](/* … */)                                              extends JavaStmt[Q]            // removed by adjust
}
// JavaExpr analogously, with `Intrinsic(...) extends JavaExpr[Phase.Adjusted]` added by adjust.

/** Where a node comes from; a node a pattern creates keeps the origin of the node it replaced. */
enum Origin {
  case Source(module: ModuleId, span: SourceSpan)
  case Replaced(by: PatternId, of: Origin)
}

/** The container from Parsed on: the split into class definitions, global code and unused code. */
final case class Program[+T](classDefinitions: Vector[T], globalCode: Vector[T], unusedCode: Vector[T]) {
  def map[U](f: T => U): Program[U]
  def addAll[U >: T](other: Program[U]): Program[U] // used at the language-independent layer only
}

/** Read-only cross-language queries on a layer; replace downcasts of `GenericAstElement`. */
trait Declarations[T] {
  def classes(program: Program[T]): Vector[ClassDeclaration]
  def functions(program: Program[T]): Vector[FunctionDeclaration]
}
trait Children[T] { def children(node: T): Seq[T] }
```

One frontend and one writer per language; path-dependent types tie the layers together:

```scala
private[conversion] trait LanguageFrontend {
  type Node[P]
  def language: ProgrammingLanguage
  def kinds: Set[SourceKind]

  def parse:     Step[RawModule,                       Program[Node[Phase.Parsed]]]
  def normalize: Step[Program[Node[Phase.Parsed]],     Program[Node[Phase.Normalized]]]
  def adjust(env: ProgrammingEnvironment):
                 Step[Program[Node[Phase.Normalized]], Program[Node[Phase.Adjusted]]]
  def lower:     Step[Program[Node[Phase.Adjusted]],   NeutralProgram]

  given declarations: Declarations[Node[Phase.Adjusted]]
}

private[conversion] trait LanguageWriter {
  def kinds: Set[SourceKind]
  def write(kind: SourceKind, human: HumanLanguage): Step[BeModule, RawModule]
}
```

A language without phase-specific nodes (possibly Snap) defines `type Node[P] = SnapNode`; its steps are then
same-type rewrites. A new language is one frontend, one writer and their registration.

### B.3 Assembly: one place, fixed order, per-layer caches

```scala
private[conversion] object Pipelines {
  private val frontends: Map[SourceKind, LanguageFrontend]
  private val writers:   Map[SourceKind, LanguageWriter]

  /** Per module up to the language-independent layer. Cache key: (text, kind) up to Normalized; plus env from Adjusted. */
  private def moduleToNeutral(module: RawModule, env: ProgrammingEnvironment): PipelineResult[NeutralProgram] = {
    val f = frontends(module.format.kind)
    (f.parse andThen f.normalize andThen f.adjust(env) andThen f.lower)(module)
  }

  /** Whole program: merge → UnifyNames → neutral patterns → binding. Cache key: (merged NeutralProgram, env). */
  val toBe: Step[(RawProgram, ProgrammingEnvironment), BeProgram]
}
```

`Step[I, O]` is the existing `SyncPipeline` / `AsyncPipeline` (same `PipelineStepInfo`, diagnostics and caching).
The order is fixed once here; frontends supply steps but do not assemble them, and out-of-order chains do not compile.

Status: done in `Pipelines` (`afterParsing`, `TextReading`, `rawToNeutral`, `rawToBe`); frontends declare
their `kinds` and read modules (`Vector[RawModule]`), and lowerings look a node's text up by its `Origin` module.
Deviations: a language's modules are read together up to the neutral layer (the lowerings use program-wide facts
within a language, e.g. a class's static members), cached by their texts; `adjust` takes no environment
(intrinsics are read at the end of `lower`, see Decisions). The merged program keeps each language's part (`NeutralRead.parts`):
binding keeps per-language semantics (unsupported parts' spelling, method names resolved by the receiver's type), so a
program of several languages is bound part by part in one context (`ParsedProgramBuilder.bindParts`), all parts'
classes and functions known to every part. `.jsh` (`JavaStatements`) modules are read like compilation units: loose
static fields and methods are module code, the other loose statements the entry function's body. `Program` has no language, and the part-based `ast/RawProgram` route is gone.

### B.4 Writing (BeExpression → Raw)

1. The layout splits the `BeProgram` into `BeModule`s by the format: per class or per part (`Archive`), or one
   module (`SingleFile`).
2. Each module is written by `writers(format.kind)` into a `RawModule`, in the Normalized form.
3. `ProjectCodec.write` packs the modules and the manifest.

Round-trip law per language pair: reading a writer's output up to Normalized gives that output again (compared via
`comparable`, which replaces today's `ast/NormalizedTree`; that name now belongs to the layer).

Status: done. `LanguageWriter` (`pipeline/writing`) with `JavaWriter`, `PythonWriter`, `SnapWriter`; `ProjectLayout`
selects their parts as modules; `ProgrammingStateConverter.toRaw` / `toBytes`. Writers report parts keyed by the
class's canonical `BeEntityName`. `WritingRoundTripLawSpec` checks the law: no normalizing pattern rewrites a writer's
output (per part and whole), and writing what was read gives the same Normalized program. `.jsh` done:
`JavaStatementsWriter` (`BeToJava` as loose code) writes global code and unused code as JShell text, which reads back
as `.java` does; `ArchiveLayout.default` round-trips. `ArchiveLayout.unusedCode` is done: archive writers write the `unused_code` functions apart
(`writeWithUnusedCodeApart`) as `UnusedCode.java` / `unused_code.py`; the frontends read a module of that reserved name
(`ModuleId.holdsUnusedCode`) into `Program.unusedCode`, lowered as module functions before the start.

### B.5 Patterns

```scala
trait ReplacementPattern[I, O]                         // as today: id, description, matches (no inverter)
trait SameLayerPattern[T] extends ReplacementPattern[T, T]

/** The only kind of step that changes a phase: a total rewrite; the compiler demands a case for every node the
  * target phase drops. Cases may delegate to named patterns (description, trace, inverse).
  */
trait PhaseRewrite[From, To] { def rewrite(program: Program[From]): StepResult[Program[To]] }
```

A layer step is one `PhaseRewrite` plus that layer's ordered same-layer patterns (e.g. `TextComparisonsToOperators`
at Adjusted, `WhileToCountingFor` at Language Independent). Applied patterns stay in step diagnostics
(`AppliedPattern`) and in `Origin.Replaced`, so diagnostics on rewritten code point at the source.

### B.6 Packages and documentation

```
vm/conversion/
  ProgrammingStateConverter.scala   public API (A.3)
  project/   formats, RawProgram, ProjectCodec, manifest        Layer 0
  layer/     Phase, Program, Origin, Step, Declarations, patterns
  java/      JavaNode[P], parse, normalize, adjust, lower, writer
  python/    the same
  snap/      the same
  neutral/   NeutralProgram, merge, UnifyNames, neutral patterns  Layer 4
  binding/   Neutral → BeProgram                                  Layer 5
  views/     Declarations instances, UML, layout-free comparison
  Pipelines.scala                   registry and assembly (B.3)
```

Status: done, with two deviations. The language packages keep their names `javacode`, `pythoncode`, `snapcode`: a
package `java` inside `vm.conversion` would shadow the root `java` package for every `java.util…` reference below it.
Built-in spellings are `intrinsics/`, and project writing is `writing/` (`LanguageWriter`, `ProjectLayout`). Visibility (S5c):
`Pipelines`, the node families and the Java/Python layer steps are `private[conversion]`; editing, analysis, feedback
and the flowchart gutters read plain results through `ProgrammingStateConverter` (`controlFlow`, `uses`,
`unsupportedParts`, `source`, `mainEntries`). `private[vm]` remains where `vm` code outside `conversion` reads a step
(`PythonSourceFactsReading`, `PythonModuleText`); the Snap packages and built-in spellings are unchanged.

Everything except the API object and `project/` is `private[conversion]`. `docs/programming-conversions.md` keeps
the B.1 table, the "not at a layer" list, the conversion rule (A.3) and links to the sources; each language package's
scaladoc lists its Parsed-only and Adjusted-only nodes and its patterns per layer.

## Current → target

| Today (`vm/pipeline`, `vm/conversion`) | Target |
| --- | --- |
| `ast/RawProgram` (texts per `ProgramPart`, one language), `RawModuleId(part, index)` | `project/RawProgram` (modules with `ModuleFormat`, mixed languages), `ModuleId(path)` |
| `ast/Program[T]` with `associatedLanguage`, `GenericAstElement` downcasts | `layer/Program[T]` without a language; `Declarations` / `Children` type classes |
| `JavaRead` / `PythonRead` after `javaSyntax` / `pythonSyntax` | `Program[JavaNode[Parsed]]`, `Program[PythonNode[Parsed]]` |
| `javaPatterns`, `pythonPatterns` (same-type on Parsed), `javaGlobalCode` | `normalize`: `PhaseRewrite` + Normalized patterns |
| `ast/NormalizedTree`, `javaNormalized`, `pythonNormalized` | `views/LayoutFreeProgram`, `comparable` |
| `ReadIntrinsicCalls`, `pythonLibraryCode` masking, unsupported nodes in the lowering | `adjust(env)` |
| `javaLowering`, `pythonLowering`, `snapLowering` | `lower` |
| `neutralReading` (`UnifyNames`, `NeutralPatterns`), `*Binding` | `Pipelines.toBe` after the merge |
| `javaUmlDiagram` from Parsed | `declarations` from Adjusted |
| `BeToJava`, `BeToPython`, `BeToSnap`, `conversion.printing` layout | `LanguageWriter` + layout (B.4) |
| `Pipelines` (public routes) | `Pipelines` (private) behind `ProgrammingStateConverter` |
| `PipelineLocation(module: String)` | `PipelineLocation(module: ModuleId)`, `Origin` on nodes |

## Decisions

- Java loose code (global code) uses the extension `.jsh` (`SourceKind.JavaStatements`), so archives without a
  manifest stay unambiguous.
- Editors focus on one language for now. Mixed-language programs are supported by the formats and the pipeline
  (reading, merging, writing), not by editor states.
- `ArchiveLayout.classOverrides` is keyed by the canonical `BeEntityName`, so an override matches its class whichever
  human-language spelling is written (`Turtle` / `Schildkröte`); names without a dictionary entry are their own
  `BeEntityName`.
- Java's Normalized form keeps `.equals` / `.isEmpty` for text (Java's `==` compares references); the adjusting step
  makes them the shared operators. Java's writer writes counting loops as `i = i + 1` / `i = i - 1`, the Normalized form.

Decisions taken while implementing (proposed; they record where the implementation differs from the sketches above):

- Built-in spellings have one implementation on the neutral node family (`ReadIntrinsicCalls`), applied as the last
  part of each frontend's `lower`, so the language-independent layer holds no language spelling. Method spellings
  depend on the receiver's type, which only binding knows, so the binder resolves them. There is therefore no
  `Intrinsic` node at Adjusted, and `adjust` takes no environment, as no adjusting decision depends on one.
- Declarations (`ProgrammingStateConverter.declarations`, editors, UML) are read from Parsed, as written. Normalizing
  moves `main` out of its class, and adjusting wraps unsupported declarations, so Adjusted no longer shows what an
  editor edits.
- Visibility: callers outside `vm` use `ProgrammingStateConverter`, and `Pipelines` is `private[vm]`. Two exceptions
  keep the language packages public. The state converters (`ProgrammingStateJavaStructured.of`, …, placed in the
  state classes by the conversion rule) use the writers. The renderers' flowchart gutters read Parsed trees.
- The language packages are `javacode`, `pythoncode` and `snapcode`. A package `java` inside `vm.conversion` would
  shadow the root `java` package.

