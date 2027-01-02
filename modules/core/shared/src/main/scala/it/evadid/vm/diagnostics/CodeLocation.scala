package it.evadid.vm.diagnostics

import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.vm.conversion.project.ModuleId
import upickle.default.ReadWriter

/** Where something is said of code: characters `span` of the text of `module`
  * ([messages](../../../../../../../../../docs/architecture/messages.md#model)). Lines and columns are derived where they
  * are shown, by [[it.evadid.vm.conversion.layer.SourceLines]] from the text the analysis read; something said of no
  * place has no location (`None`).
  */
final case class CodeLocation(module: ModuleId, span: SourceSpan) derives ReadWriter {
  /** The point where it starts: a place on a line that names no code there. */
  def start: CodeLocation = copy(span = SourceSpan(span.start, span.start, span.startLine, span.startLine))

  /** Whether `other` lies within this location: in the same module, inside its span. */
  def contains(other: CodeLocation): Boolean = module == other.module && span.contains(other.span)
}
