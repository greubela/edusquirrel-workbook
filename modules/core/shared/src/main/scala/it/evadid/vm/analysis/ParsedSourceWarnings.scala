package it.evadid.vm.analysis

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{SourceIdentity, SourceLines, SourceSpan}
import it.evadid.vm.state.ProgrammingStateTextBased.SingleModule

/** Warnings at the spans reading records: what it cannot represent and what binding leaves unsupported. */
private[analysis] object ParsedSourceWarnings {
  def at(source: String, kind: SourceWarning.Kind, subject: String, span: SourceSpan, reason: String = ""): SourceWarning = {
    val lines = SourceLines(source)
    SourceWarning(kind, subject, lines.line(span.start), lines.column(span.start), lines.line(span.end), lines.column(span.end),
      Option(reason).filter(_.nonEmpty))
  }

  /** `syntaxWarnings` of `module`'s text, then the parts reading keeps unsupported or unreadable
    * ([[ProgrammingStateConverter.unsupportedParts]]), each warning once, then the placeholders binding to the state's
    * dependencies made where reading had a supported form ([[bound]]).
    */
  def located(module: SingleModule, syntaxWarnings: Seq[SourceWarning]): Seq[SourceWarning] = {
    val (state, text) = (module.state, module.text)
    // An unreadable part names no reason, so that it is the same warning as the syntax warning at its place.
    val known = (syntaxWarnings ++ ProgrammingStateConverter.unsupportedParts(state).map(part =>
      if part.unreadable then at(text, SourceWarning.Kind.Unreadable, part.label, part.span)
      else at(text, SourceWarning.Kind.Unsupported, part.label, part.span, part.reason))).distinct
    known ++ ProgrammingStateConverter.read(state).toOption.toSeq.flatMap(read => bound(text, read.sourceOrigins, known))
  }

  /** Placeholders that binding made where the neutral model had a supported form, such as indexing a value that is
    * not known to be a list, at the source spans binding recorded for them; spans `known` already marks are skipped.
    */
  private def bound(source: String, origins: Map[SourceIdentity[BeExpression], SourceSpan], known: Seq[SourceWarning]): Seq[SourceWarning] = {
    def place(warning: SourceWarning) = (warning.startLine, warning.startColumn, warning.endLine, warning.endColumn)

    val marked = known.map(place).toSet
    origins.toSeq.collect { case (identity, span) if identity.value.isInstanceOf[BeExpressionUnsupported] =>
      val unsupported = identity.value.asInstanceOf[BeExpressionUnsupported]
      at(source, SourceWarning.Kind.Unsupported, unsupported.originalSource, span, unsupported.reason)
    }.filterNot(warning => marked(place(warning))).sortBy(warning => (warning.startLine, warning.startColumn))
  }
}
