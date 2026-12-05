# Layered pipeline with typed layers — proposal

Implemented, with the deviations noted per section; status in [GOALS.md](GOALS.md). It refines the layers of
[DESIGN.md](DESIGN.md) and the writers of [WRITE_PIPELINES.md](WRITE_PIPELINES.md); where they differ, this file
applies. The maintained description is [programming conversions](../../docs/programming-conversions.md).

Two decisions shape everything else:

1. **What a layer depends on decides its cache key and the point where modules merge.** Parsed and Normalized
   (and Adjusted) depend on module texts only; Language Independent and BeExpression on the whole program (names and
   calls cross modules), BeExpression also on the program's dependencies. Modules are therefore processed one by one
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
  case Annotated extends ModuleEncoding("annotated") // JSON envelope: kind, text, dependencies (.evajava, .evapy, .evasnap)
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

The archive manifest (`project.json`: each entry's path and `ModuleFormat`, the program's dependencies)
is a persisted format: explicit literals, a snapshot spec, no earlier readers.

`Annotated` is Raw text plus the program's dependencies (Snap keeps its meta information, variable types and custom
block signatures, in its XML's header). It is **not** a serialized AST: a persisted AST would tie stored files to node types, so every AST
change would remove saved data.

### A.2 Layer 0: Raw

```scala
/** A module's stable identity: its archive path, or a derived name for single files. Not its role. */
final case class ModuleId(path: String)

final case class TextBasedProgramModule(id: ModuleId, format: ModuleFormat, text: String)

/** Layer 0: a program as module texts, possibly in several languages. States hold it, edits change it, and every
  * other layer is derived from it.
  */
final case class RawProgram(modules: Vector[TextBasedProgramModule], dependencies: Set[BeDependency]) {
  def module(id: ModuleId): Option[TextBasedProgramModule]
  def withModule(module: TextBasedProgramModule): RawProgram                  // replace by id or append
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
program text or dependencies. No tokenizing or parsing; `ModuleId` keys caches, diagnostics and edits.
Malformed archives or envelopes are rejected at this storage boundary. Reads are asynchronous so browsers can use native
`DecompressionStream` for standard ZIP DEFLATE, while JVM reads use the standard inflater. Writes stay synchronous.
See [project formats](../../docs/programming-project-formats.md).

### A.3 Public API: the only external entry point

`ProgrammingStateConverter` is the one public object; its members are listed in
[programming conversions](../../docs/programming-conversions.md#hard-rule-three-converters-one-implementation-each).
Public besides it: `project/` (formats, `RawProgram`), result and view types. Layers, steps, patterns and node
families are `private[conversion]`, so callers cannot reach uncached steps, skip layers or duplicate dispatch. Results
are `PipelineResult`s located by `(ModuleId, SourceSpan)`; caching lives behind the API, per layer.

The hard conversion rule becomes: bytes ↔ Raw — one language-independent codec; Raw → Be — one frontend per
language, merged at the language-independent layer; Be → Raw — one writer per language. States hold a `RawProgram`
plus derivations; modules carry their language.

## Part B — Pipeline with typed layers

### B.1 Layers and responsibilities

| # | Layer | Type | Responsible for | Invariant | Depends on | Read by |
| --- | --- | --- | --- | --- | --- | --- |
| 0 | Raw | `RawProgram` | I/O, storage, edits, cache identity | lossless; nothing parsed | — | states, editors, I/O |
| 1 | Parsed | `Program[L.Node[Parsed]]` | the language's full grammar; exact spans; comments; unreadable text kept as `Unparsable`; split into classes / global / unused code | every character belongs to a node; nothing dropped | module text | highlighting, error markers |
| 2 | Normalized | `Program[L.Node[Normalized]]` | canonical form with unchanged behavior: `x += 1` → `x = x + 1`, `i++`, Java `main` → global code (Java keeps `equals` for text) | sugar nodes cannot occur (types) | module text | layout-free comparison, writers' target form |
| 3 | Adjusted | `Program[L.Node[Adjusted]]` | anything `BeExpression` cannot represent → `Unsupported(reason)` | only representable nodes plus `Unsupported` | module texts | lowering |
| 4 | Language Independent | `NeutralProgram` | one node family for all languages; built-in spellings read (`ReadIntrinsicCalls`, end of `lower`); **modules merged**; neutral patterns | no language syntax; one program | all modules | binding |
| 5 | BeExpression | `BeProgram` | fully typed and bound to the program's dependencies; the single source of truth | survives every writer's round trip | whole program + dependencies | interpreter, execution, graders, writers |

Not at a layer: no rewrites at Parsed; no removal of unsupported nodes at Normalized; no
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

  def parse:     Step[TextBasedProgramModule,                       Program[Node[Phase.Parsed]]]
  def normalize: Step[Program[Node[Phase.Parsed]],     Program[Node[Phase.Normalized]]]
  def adjust:    Step[Program[Node[Phase.Normalized]], Program[Node[Phase.Adjusted]]]
  def lower:     Step[Program[Node[Phase.Adjusted]],   NeutralProgram]

  given declarations: Declarations[Node[Phase.Adjusted]]
}

private[conversion] trait LanguageWriter {
  def kinds: Set[SourceKind]
  def write(kind: SourceKind, human: HumanLanguage): Step[BeModule, TextBasedProgramModule]
}
```

A language without phase-specific nodes (possibly Snap) defines `type Node[P] = SnapNode`; its steps are then
same-type rewrites. A new language is one frontend, one writer and their registration.

### B.3 Assembly: one place, fixed order, per-layer caches

`Pipelines` (`private[conversion]`) assembles the frontends' steps in the fixed order (`snapFromParsed`,
`TextReading`, `rawToNeutral`, `rawToBe`, `snapToBe`); frontends supply steps but do not assemble them, and
out-of-order chains do not compile. `Step[I, O]` is `SyncPipeline` / `AsyncPipeline` (`PipelineStepInfo`, diagnostics,
caching).

Deviations: a text language's modules are read one by one as long as possible; what needs other modules' facts (a
class's static members, the starts' numbering) runs in the language's whole-program stage, per module with the
modules' summarized facts (GOALS.md, per-module reading); `adjust` takes no environment (see Decisions). The
merged program keeps each language's part, as binding keeps per-language semantics. `.jsh` modules are read like
compilation units: loose static fields and methods are module code, other loose statements the entry function's body.

### B.4 Writing (BeExpression → Raw)

1. The layout splits the `BeProgram` into `BeModule`s by the format: per class or per part (`Archive`), or one
   module (`SingleFile`).
2. Each module is written by `writers(format.kind)` into a `TextBasedProgramModule`, in the Normalized form.
3. `ProjectCodec.write` packs the modules and the manifest.

Round-trip law per language pair: reading a writer's output up to Normalized gives that output again (compared via
`comparable`, which replaces today's `ast/NormalizedTree`; that name now belongs to the layer).

Implemented by `LanguageWriter` (`conversion/writing`; `JavaWriter`, `JavaStatementsWriter`, `PythonWriter`,
`SnapWriter`) and `ProjectLayout`; `WritingRoundTripLawSpec` checks the law
([writing a project](../../docs/programming-project-formats.md#writing-a-project)).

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
  neutral/   NeutralProgram, merge, neutral patterns              Layer 4
  binding/   Neutral → BeProgram                                  Layer 5
  views/     Declarations instances, UML, layout-free comparison
  Pipelines.scala                   registry and assembly (B.3)
```

Deviations: the language packages are `javacode`, `pythoncode`, `snapcode` (a package `java` inside `vm.conversion`
would shadow the root `java` package); built-in spellings are `intrinsics/`, project writing `writing/`. Everything
except the API object, `project/` and the types its signatures name is `private[conversion]`; `private[vm]` remains
only where `vm` code outside `conversion` reads a step (`PythonSourceFactsReading`).

## Decisions

- Java loose code (global code) uses the extension `.jsh` (`SourceKind.JavaStatements`), so archives without a
  manifest stay unambiguous.
- Editors focus on one language for now. Mixed-language programs are supported by the formats and the pipeline
  (reading, merging, writing), not by editor states.
- `ArchiveLayout.classOverrides` is keyed by the canonical `BeEntityName`, so an override matches its class whichever
  human-language spelling of a library class is written (`Turtle` / `Schildkröte`).
- Java's Normalized form keeps `.equals` / `.isEmpty` for text (Java's `==` compares references); the adjusting step
  makes them the shared operators. Java's writer writes counting loops as `i = i + 1` / `i = i - 1`, the Normalized form.

Decisions taken while implementing (they record where the implementation differs from the sketches above):

- Built-in spellings have one implementation on the neutral node family (`ReadIntrinsicCalls`), applied as the last
  part of each frontend's `lower`, so the language-independent layer holds no language spelling. Method spellings
  depend on the receiver's type, which only binding knows, so the binder resolves them. There is therefore no
  `Intrinsic` node at Adjusted, and `adjust` takes no environment, as no adjusting decision depends on one.
- Declarations (`SourceView`, editors, UML) are read from Parsed, as written. Normalizing
  moves `main` out of its class, and adjusting wraps unsupported declarations, so Adjusted no longer shows what an
  editor edits.

