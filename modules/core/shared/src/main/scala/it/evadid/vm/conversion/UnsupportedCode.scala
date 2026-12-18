package it.evadid.vm.conversion

import it.evadid.vm.conversion.neutral.{NeutralExpression, NeutralProgram, NeutralStatement}
import it.evadid.vm.conversion.project.RawProgram
import it.evadid.vm.diagnostics.{Diagnostic, TextRange}

/** The parts of a Java or Python text that reading keeps without a shared form
  * ([[ProgrammingStateConverter.unsupported]]), as diagnostics: an unreadable statement by its first line, code without
  * a shared form by its first line (a statement) or as written (an expression), for the reason reading states.
  */
private[conversion] object UnsupportedCode {
  /** The parts the lowering of `raw`'s module keeps unsupported, in tree order; a lowering that fails is one part where
    * it fails, if it names a place.
    */
  def of(raw: RawProgram): Vector[Diagnostic] = Pipelines.parse(raw).toOption.fold(Vector.empty) { parsed =>
    val text = parsed.source.texts.values.head
    Pipelines.textToNeutral(raw).toEither.fold(
      error => error.error.span.toVector.map(span => Diagnostic.unsupported(firstLine(span.text(text)), TextRange.of(text, span), error.text)),
      in(_, text))
  }

  /** The parts the lowering of `raw`'s module keeps unsupported, as [[of]] finds them; none where the lowering fails. */
  def kept(raw: RawProgram): Vector[Diagnostic] = Pipelines.parse(raw).toOption.fold(Vector.empty) { parsed =>
    Pipelines.textToNeutral(raw).toOption.fold(Vector.empty)(in(_, parsed.source.texts.values.head))
  }

  private def firstLine(source: String): String = source.trim.linesIterator.nextOption().getOrElse("")

  private def in(program: NeutralProgram, text: String): Vector[Diagnostic] = program.subtree.toVector.flatMap {
    case problem: NeutralStatement.Unsupported => problem.origin.map { span =>
      val location = TextRange.of(text, span)
      if problem.unparsable then Diagnostic.unreadable(firstLine(problem.source), location)
      else Diagnostic.unsupported(firstLine(problem.source), location, problem.reason)
    }
    case problem: NeutralExpression.Unsupported => problem.origin.map(span => Diagnostic.unsupported(problem.source, TextRange.of(text, span), problem.reason))
    case _ => None
  }.distinct
}
