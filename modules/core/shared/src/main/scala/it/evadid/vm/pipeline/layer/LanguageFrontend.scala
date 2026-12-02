package it.evadid.vm.pipeline.layer

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.pipeline.SyncPipeline
import it.evadid.vm.pipeline.ast.{GenericAstElement, Program}
import it.evadid.vm.pipeline.neutral.NeutralProgram

/** A program read from `source`, at the layer its trees have; the lowering keeps the text of unsupported parts. */
final case class SourceProgram[+T <: GenericAstElement](source: String, program: Program[T])

/** One language's reading up to the language-independent layer: its four layer steps, each typed by the layers it
  * connects ([[Phase]]), so they only compose in their order. A frontend supplies the steps; the assembly
  * ([[it.evadid.vm.pipeline.ControllerPipelines]]) composes them and keeps the per-layer caches.
  *
  *  - `parse`: the input as written (Parsed).
  *  - `normalize`: the canonical form, with the language's own normalizing patterns (Normalized).
  *  - `adjust`: only what the shared tree can represent, the rest unsupported parts with their reasons (Adjusted).
  *  - `lower`: the language-neutral program, calls in the language's spelling of built-ins read as their shared meaning.
  */
trait LanguageFrontend {
  type Input
  type Layer[P]
  type Lowered

  def language: ProgrammingLanguage
  def parse: SyncPipeline[Input, Layer[Phase.Parsed]]
  def normalize: SyncPipeline[Layer[Phase.Parsed], Layer[Phase.Normalized]]
  def adjust: SyncPipeline[Layer[Phase.Normalized], Layer[Phase.Adjusted]]
  def lower: SyncPipeline[Layer[Phase.Adjusted], Lowered]
}

/** A frontend reading a text into one syntax tree per module of the node family `Node`. */
trait TextFrontend extends LanguageFrontend {
  type Node[P] <: GenericAstElement
  final type Input = String
  final type Layer[P] = SourceProgram[Node[P]]
  final type Lowered = NeutralProgram
}
