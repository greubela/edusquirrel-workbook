package it.evadid.vm.code.errors

import it.evadid.vm.conversion.layer.{SourceLines, SourceSpan}
import upickle.default.ReadWriter
import upickle.implicits.key

/** Why an attempted language conversion failed (parse or translate). Unknown `toLanguage` targets use [[UnsupportedOperationException]] instead. */
enum ProgrammingConversionKind derives ReadWriter {
  @key("unparsable")
  case Unparsable
  @key("unsupported-construct")
  case UnsupportedConstruct
}

/**
  * Conversion failure metadata. `line` and `column` are 1-based when a parser or
  * diagnostic reports them.
  */
final case class ProgrammingConversionError(
    kind: ProgrammingConversionKind,
    line: Option[Int] = None,
    column: Option[Int] = None,
    span: Option[SourceSpan] = None
) derives ReadWriter

/** Conversion failure that remains an [[IllegalArgumentException]] for existing callers. */
final class ProgrammingConversionException(
    message: String,
    val error: ProgrammingConversionError
) extends IllegalArgumentException(message)

object ProgrammingConversionException {
  def unsupported(message: String, line: Option[Int] = None, column: Option[Int] = None): ProgrammingConversionException =
    new ProgrammingConversionException(message, ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct, line, column))

  def unparsable(message: String, line: Option[Int] = None, column: Option[Int] = None): ProgrammingConversionException =
    new ProgrammingConversionException(message, ProgrammingConversionError(ProgrammingConversionKind.Unparsable, line, column))

  /** A failure at a character offset of `source`, reported as a 1-based line and column. */
  def at(kind: ProgrammingConversionKind, message: String, source: String, offset: Option[Int]): ProgrammingConversionException = {
    val (lines, bounded) = (SourceLines(source), offset.map(_.max(0).min(source.length)))
    new ProgrammingConversionException(message, ProgrammingConversionError(kind, bounded.map(lines.line), bounded.map(lines.column)))
  }
}
