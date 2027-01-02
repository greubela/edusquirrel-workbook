package it.evadid.vm.conversion.layer

import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.diagnostics.CodeLocation
import scala.annotation.tailrec

/** Where a syntax node comes from: read from a module's text, or created by a pattern for the node it replaced. A node
  * a pattern creates keeps the origin of what it replaced, so diagnostics on rewritten code point at the source.
  */
private[conversion] sealed trait Origin {
  /** The module of the text this node stands for. */
  def module: ModuleId

  /** The text this node stands for. */
  def span: SourceSpan

  /** The text this node stands for, in its module. */
  final def location: CodeLocation = CodeLocation(module, span)

  /** The origin of a node `pattern` creates in place of this one. */
  final def replacedBy(pattern: PatternId): Origin = Origin.Replaced(pattern, this)

  /** Whether `pattern` created this node, or the one a later pattern created it from. */
  @tailrec final def isReplacedBy(pattern: PatternId): Boolean = this match {
    case Origin.Replaced(by, of) => by == pattern || of.isReplacedBy(pattern)
    case _: Origin.Source => false
  }
}

private[conversion] object Origin {
  /** Read from `span` of `module`. */
  final case class Source(module: ModuleId, span: SourceSpan) extends Origin

  /** Created by the pattern `by` in place of the node from `of`; the pattern's applied-pattern diagnostics name it too. */
  final case class Replaced(by: PatternId, of: Origin) extends Origin {
    override def module: ModuleId = of.module

    override def span: SourceSpan = of.span
  }
}
