package it.evadid.vm.analysis

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{SourceIdentity, SourceLines, SourceSpan}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation

/** Warnings at the spans reading records: what it cannot represent and what binding leaves unsupported. */
private[analysis] object ParsedSourceWarnings {
  def at(source: String, kind: SourceWarning.Kind, subject: String, span: SourceSpan): SourceWarning = {
    val lines = SourceLines(source)
    SourceWarning(kind, subject, lines.line(span.start), lines.column(span.start), lines.line(span.end), lines.column(span.end))
  }

  /** `syntaxWarnings` of `state`'s text, then the parts reading keeps unsupported or unreadable
    * ([[ProgrammingStateConverter.unsupportedParts]]), each warning once, then the placeholders binding to the state's
    * dependencies made where reading had a supported form ([[bound]]).
    */
  def located(state: ProgrammingStateInternalRepresentation, syntaxWarnings: Seq[SourceWarning]): Seq[SourceWarning] = {
    val text = state.text
    val known = (syntaxWarnings ++ ProgrammingStateConverter.unsupportedParts(state.raw).map(part => at(text,
      if part.unreadable then SourceWarning.Kind.Unreadable else SourceWarning.Kind.Unsupported, part.label, part.span))).distinct
    known ++ ProgrammingStateConverter.read(state.raw).toOption.toSeq.flatMap(read => bound(text, read.sourceOrigins, known))
  }

  /** Placeholders that binding made where the neutral model had a supported form, such as indexing a value that is
    * not known to be a list, at the source spans binding recorded for them; spans `known` already marks are skipped.
    */
  private def bound(source: String, origins: Map[SourceIdentity[BeExpression], SourceSpan], known: Seq[SourceWarning]): Seq[SourceWarning] = {
    def place(warning: SourceWarning) = (warning.startLine, warning.startColumn, warning.endLine, warning.endColumn)
    val marked = known.map(place).toSet
    origins.toSeq.collect { case (identity, span) if identity.value.isInstanceOf[BeExpressionUnsupported] =>
      at(source, SourceWarning.Kind.Unsupported, identity.value.asInstanceOf[BeExpressionUnsupported].originalSource, span)
    }.filterNot(warning => marked(place(warning))).sortBy(warning => (warning.startLine, warning.startColumn))
  }
}
