package it.evadid.vm.analysis

import it.evadid.vm.conversion.neutral.{NeutralExpression, NeutralProgram, NeutralStatement}
import it.evadid.vm.conversion.layer.{SourceLines, SourceSpan}
/** Adapter diagnostics use the syntax occurrence carried through the neutral model. */
private[analysis] object ParsedSourceWarnings {
  def at(source: String, kind: SourceWarning.Kind, subject: String, span: SourceSpan): SourceWarning = {
    val lines = SourceLines(source)
    SourceWarning(kind, subject, lines.line(span.start), lines.column(span.start), lines.line(span.end), lines.column(span.end))
  }

  def of(source: String, program: NeutralProgram): Seq[SourceWarning] = {
    def visit(value: Any): Seq[SourceWarning] = value match {
      case problem: NeutralStatement.Unsupported => problem.origin.toSeq.map(span => at(source,
        if problem.unparsable then SourceWarning.Kind.Unreadable else SourceWarning.Kind.Unsupported,
        problem.source.trim.linesIterator.nextOption().getOrElse(""), span))
      case problem: NeutralExpression.Unsupported => problem.origin.toSeq.map(at(source, SourceWarning.Kind.Unsupported, problem.source, _))
      case Some(value) => visit(value)
      case values: Iterable[?] => values.toSeq.flatMap(visit)
      case _: SourceSpan => Nil
      case product: Product => product.productIterator.toSeq.flatMap(visit)
      case _ => Nil
    }
    visit(program).distinct
  }

  /** Placeholders that binding made where the neutral model had a supported form, such as indexing a value that is
    * not known to be a list, at the source spans binding recorded for them; spans `known` already marks are skipped.
    */
  def bound(source: String, origins: Map[it.evadid.vm.conversion.layer.SourceIdentity[it.evadid.vm.code.abstractions.BeExpression], SourceSpan],
      known: Seq[SourceWarning]): Seq[SourceWarning] = {
    def place(warning: SourceWarning) = (warning.startLine, warning.startColumn, warning.endLine, warning.endColumn)
    val marked = known.map(place).toSet
    origins.toSeq.collect { case (identity, span) if identity.value.isInstanceOf[it.evadid.vm.code.errors.BeExpressionUnsupported] =>
      at(source, SourceWarning.Kind.Unsupported, identity.value.asInstanceOf[it.evadid.vm.code.errors.BeExpressionUnsupported].originalSource, span)
    }.filterNot(warning => marked(place(warning))).sortBy(warning => (warning.startLine, warning.startColumn))
  }
}
