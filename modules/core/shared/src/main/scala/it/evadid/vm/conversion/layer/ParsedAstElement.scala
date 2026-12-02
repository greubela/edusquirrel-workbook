package it.evadid.vm.conversion.layer

import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.conversion.layer.GenericAstElement
import it.evadid.vm.conversion.layer.Origin

/** Module 1: an element read from source text, with its [[Origin]]: the module and the characters it covers there
  * ([[SourceSpan]], UTF-16 offsets and lines), or the step that created it in place of such an element. The text itself
  * is kept once, by the module.
  */
trait ParsedAstElement extends GenericAstElement {
  def origin: Origin

  /** The characters of the source text this element stands for. */
  final def span: SourceSpan = origin.span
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
