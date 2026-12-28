package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleId, TextBasedProgramModule, SourceKind}
import it.evadid.vm.conversion.ReadLanguageProfile
import it.evadid.vm.conversion.layer.SyncPipeline
import it.evadid.vm.conversion.layer.{GenericAstElement, Program}
import it.evadid.vm.conversion.neutral.NeutralProgram
import it.evadid.vm.conversion.layer.ParsedAstElement

/** A program read from the texts of its modules, at the layer its trees have; the lowering keeps the text of
  * unsupported parts, looked up by each node's origin ([[textOf]]).
  */
private[conversion] final case class SourceProgram[+T <: GenericAstElement](texts: Map[ModuleId, String], program: Program[T]) {
  /** The text of the module `node` was read from. */
  def textOf(node: ParsedAstElement): String = texts(node.origin.module)
}

/** One language's reading up to the language-independent layer: its layer steps, each typed by the layers it connects
  * ([[Phase]]), so they only compose in their order. A frontend supplies the steps; the assembly
  * ([[it.evadid.vm.conversion.Pipelines]]) composes them, keeps the per-layer caches and merges the languages'
  * programs at the language-independent layer.
  *
  *  - `parse`: the input as written (Parsed).
  *  - `normalize`: the canonical form, with the language's own normalizing patterns (Normalized), of a whole read
  *    program (round trips compare it).
  *
  * The later layers differ: Snap reads one document ([[it.evadid.vm.conversion.snapcode.SnapFrontend]]), the text
  * languages read module by module ([[TextFrontend]]).
  */
private[conversion] trait LanguageFrontend {
  type Input
  type Layer[P]

  /** The profile of the language this frontend reads. */
  def profile: ReadLanguageProfile

  final def language: ProgrammingLanguage = profile.language

  /** The source kinds whose modules this frontend reads ([[it.evadid.vm.conversion.project.SourceKind]]). */
  def kinds: Set[SourceKind]

  /** The patterns its layers apply, per layer in pipeline order, each layer's in the order its step applies them. */
  def patterns: Vector[LayerPatterns]

  def parse: SyncPipeline[Input, Layer[Phase.Parsed]]

  def normalize: SyncPipeline[Layer[Phase.Parsed], Layer[Phase.Normalized]]
}

/** A frontend reading the texts of its modules into one syntax tree per module of the node family `Node`, as long as
  * possible module by module, then as the whole program:
  *
  *  - `local`: a module's steps that need nothing of the other modules, from its Parsed tree to the layer `LocalPhase`
  *    ([[it.evadid.vm.conversion.Pipelines.TextReading.local]] keeps them per module text, so editing one module reads
  *    only that module again).
  *  - `resolving`: the whole-program stage of the modules' local results, in program order: the steps that need facts of
  *    other modules (the names they declare, which classes hold a program's start) still run per module, each with the
  *    facts the program's modules summarize (kept per module and facts); then the modules' parts are joined into the
  *    language's neutral program, numbering and resolving what spans modules. Calls between languages are resolved
  *    when the languages' programs are bound together ([[it.evadid.vm.conversion.binding.ParsedProgramBuilder.bindParts]]).
  */
private[conversion] trait TextFrontend extends LanguageFrontend {
  type Node[P] <: ParsedAstElement
  final type Input = Vector[TextBasedProgramModule]
  final type Layer[P] = SourceProgram[Node[P]]

  /** The layer a module's module-local steps end at. */
  type LocalPhase

  def local: SyncPipeline[Layer[Phase.Parsed], Layer[LocalPhase]]

  def resolving: SyncPipeline[Vector[Layer[LocalPhase]], NeutralProgram]

  /** The kind a single text is read as. */
  def kind: SourceKind

  /** What the ids of the language's steps start with (`java-syntax`, `arduino-syntax`). */
  final def stepPrefix: String = PipelineSteps.languagePrefix(language)

  /** The module a single text is read as. */
  final def module: ModuleId = ModuleId.forKind(kind)

  /** What the language answers about its texts read as written, from their Parsed trees. */
  def trees: ParsedReading[Node]

  /** The tokens of a module's text, comments included ([[SourceLayout]]). */
  def tokens(text: String): Vector[SourceToken]

  /** `text`, read as `tree`, with the whitespace between its tokens laid out in the language's [[LayoutStyle]] within
    * `within` (the whole text without one); `None` where the text's layout cannot be read.
    */
  def laidOut(text: String, tree: Node[Phase.Parsed], within: Option[SourceSpan]): Option[String]

  /** A single text as the one module it is read as. */
  final def single(text: String): Vector[TextBasedProgramModule] = Vector(TextBasedProgramModule(module, ModuleFormat(kind, ModuleEncoding.Source), text))
}
