package it.evadid.vm.conversion

import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.vm.conversion.neutral.{NeutralExpression, NeutralProgram, NeutralStatement}
import it.evadid.vm.conversion.project.RawProgram

/** A part of a Java or Python text that reading keeps without a shared form ([[ProgrammingStateConverter.unsupportedParts]]),
  * at `span`: `label` names it (a statement by its first line, an expression as written); `unreadable` when the grammar
  * cannot read it.
  */
final case class UnsupportedPart(span: SourceSpan, label: String, unreadable: Boolean)

object UnsupportedPart {
  /** The parts the lowering of `raw`'s module keeps unsupported, in tree order; a lowering that fails is one part where
    * it fails, if it names a place.
    */
  private[conversion] def of(raw: RawProgram): Vector[UnsupportedPart] = Pipelines.parse(raw).toOption.fold(Vector.empty) { parsed =>
    val lowered = parsed match {
      case ParsedProgram.Java(read) => Pipelines.java.fromParsed(read)
      case ParsedProgram.Python(read) => Pipelines.python.fromParsed(read)
    }
    val text = parsed.source.texts.values.head
    lowered.toEither.fold(error => error.error.span.toVector.map(span => UnsupportedPart(span, firstLine(span.text(text)), unreadable = false)), in)
  }

  private def firstLine(source: String): String = source.trim.linesIterator.nextOption().getOrElse("")

  private def in(program: NeutralProgram): Vector[UnsupportedPart] = {
    def visit(value: Any): Vector[UnsupportedPart] = value match {
      case problem: NeutralStatement.Unsupported =>
        problem.origin.toVector.map(UnsupportedPart(_, firstLine(problem.source), problem.unparsable))
      case problem: NeutralExpression.Unsupported => problem.origin.toVector.map(UnsupportedPart(_, problem.source, unreadable = false))
      case Some(value) => visit(value)
      case values: Iterable[?] => values.toVector.flatMap(visit)
      case _: SourceSpan => Vector.empty
      case product: Product => product.productIterator.toVector.flatMap(visit)
      case _ => Vector.empty
    }
    visit(program).distinct
  }
}
