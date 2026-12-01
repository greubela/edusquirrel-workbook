package it.evadid.vm.pipeline.parsed

import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.pipeline.ast.GenericAstElement

/** Module 1: an element read from source text, with the characters it covers in its module ([[SourceSpan]], UTF-16
  * offsets and lines). The text itself is kept once, by the module ([[ParsedProgram.text]]).
  */
trait ParsedAstElement extends GenericAstElement {
  def span: SourceSpan
}

/** Text the grammar cannot read; it stays in the tree, so nothing is silently dropped. */
trait UnparsableAstElement extends ParsedAstElement {
  def reason: String
  override def children: Seq[GenericAstElement] = Nil
}

/** Valid source without a shared form (an interface, an annotation, …), kept with the reason. */
trait UnsupportedAstElement extends ParsedAstElement {
  def reason: String
}
