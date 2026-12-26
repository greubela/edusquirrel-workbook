package it.evadid.vm.conversion

import it.evadid.vm.conversion.neutral.{NeutralExpression, NeutralProgram, NeutralStatement}
import it.evadid.vm.conversion.project.RawProgram
import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind, Severity}

/** The parts of a Java or Python text that reading keeps without a shared form
  * ([[ProgrammingStateConverter.unsupported]]), as diagnostics: an unreadable statement by its first line, code without
  * a shared form by its first line (a statement) or as written (an expression), for the reason reading states.
  */
private[conversion] object UnsupportedCode {
  /** The parts the lowering of `raw`'s module keeps unsupported, in tree order; a lowering that fails is one part where
    * it fails, if it names a place.
    */
  def of(raw: RawProgram): Vector[Diagnostic] = Pipelines.parse(raw).toOption.fold(Vector.empty) { parsed =>
    val texts = parsed.source.texts
    Pipelines.textToNeutral(raw).toEither.fold(
      error => error.diagnostic.location.toVector.flatMap(location => texts.get(location.module).map { text =>
        val subject = firstLine(location.span.text(text))
        error.diagnostic.kind match {
          case DiagnosticKind.Unsupported(reason) => Diagnostic.unsupported(subject, Some(location), reason)
          case _ => error.diagnostic.copy(severity = Severity.Error, subject = subject)
        }
      }),
      in(_))
  }

  /** The parts the lowering of `raw`'s module keeps unsupported, as [[of]] finds them; none where the lowering fails. */
  def kept(raw: RawProgram): Vector[Diagnostic] = Pipelines.parse(raw).toOption.fold(Vector.empty) { parsed =>
    Pipelines.textToNeutral(raw).toOption.fold(Vector.empty)(in)
  }

  private def firstLine(source: String): String = source.trim.linesIterator.nextOption().getOrElse("")

  private def in(program: NeutralProgram): Vector[Diagnostic] = program.subtree.toVector.flatMap {
    case problem: NeutralStatement.Unsupported => problem.origin.map { at =>
      val location = Some(at)
      if problem.unparsable then Diagnostic.unreadable(firstLine(problem.source), location)
      else Diagnostic.unsupported(firstLine(problem.source), location, problem.reason)
    }
    case problem: NeutralExpression.Unsupported => problem.origin.map(at => Diagnostic.unsupported(problem.source, Some(at), problem.reason))
    case _ => None
  }.distinct
}
