package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleId, TextBasedProgramModule, SourceKind}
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

/** One language's reading up to the language-independent layer: its four layer steps, each typed by the layers it
  * connects ([[Phase]]), so they only compose in their order. A frontend supplies the steps; the assembly
  * ([[it.evadid.vm.conversion.Pipelines]]) composes them, keeps the per-layer caches and merges the languages'
  * programs at the language-independent layer.
  *
  *  - `parse`: the input as written (Parsed).
  *  - `normalize`: the canonical form, with the language's own normalizing patterns (Normalized).
  *  - `adjust`: only what the shared tree can represent, the rest unsupported parts with their reasons (Adjusted).
  *  - `lower`: the language-neutral program, calls in the language's spelling of built-ins read as their shared meaning.
  */
private[conversion] trait LanguageFrontend {
  type Input
  type Layer[P]
  type Lowered

  def language: ProgrammingLanguage

  /** The source kinds whose modules this frontend reads ([[it.evadid.vm.conversion.project.SourceKind]]). */
  def kinds: Set[SourceKind]

  /** The patterns its layers apply, per layer in pipeline order, each layer's in the order its step applies them. */
  def patterns: Vector[LayerPatterns]

  def parse: SyncPipeline[Input, Layer[Phase.Parsed]]
  def normalize: SyncPipeline[Layer[Phase.Parsed], Layer[Phase.Normalized]]
  def adjust: SyncPipeline[Layer[Phase.Normalized], Layer[Phase.Adjusted]]
  def lower: SyncPipeline[Layer[Phase.Adjusted], Lowered]
}

/** A frontend reading the texts of its modules into one syntax tree per module of the node family `Node`. */
private[conversion] trait TextFrontend extends LanguageFrontend {
  type Node[P] <: ParsedAstElement
  final type Input = Vector[TextBasedProgramModule]
  final type Layer[P] = SourceProgram[Node[P]]
  final type Lowered = NeutralProgram

  /** The kind a single text is read as. */
  def kind: SourceKind

  /** The module a single text is read as. */
  final def module: ModuleId = ModuleId.forKind(kind)

  /** A single text as the one module it is read as. */
  final def single(text: String): Vector[TextBasedProgramModule] = Vector(TextBasedProgramModule(module, ModuleFormat(kind, ModuleEncoding.Source), text))
}
