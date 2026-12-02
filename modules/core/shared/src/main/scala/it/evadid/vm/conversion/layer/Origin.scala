package it.evadid.vm.conversion.layer

import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.conversion.layer.PipelineStepId

/** Where a syntax node comes from: read from a module's text, or created by a step for the node it replaced. A node a
  * step creates keeps the origin of what it replaced, so diagnostics on rewritten code point at the source.
  */
sealed trait Origin {
  /** The module of the text this node stands for. */
  def module: ModuleId

  /** The text this node stands for. */
  def span: SourceSpan

  /** The origin of a node `step` creates in place of this one. */
  final def replacedBy(step: PipelineStepId): Origin = Origin.Replaced(step, this)
}

object Origin {
  /** Read from `span` of `module`. */
  final case class Source(module: ModuleId, span: SourceSpan) extends Origin

  /** Created by the step `by` in place of the node from `of`. */
  final case class Replaced(by: PipelineStepId, of: Origin) extends Origin {
    override def module: ModuleId = of.module
    override def span: SourceSpan = of.span
  }
}
