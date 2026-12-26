package it.evadid.vm.code.errors

import it.evadid.vm.conversion.layer.{SourceLines, SourceSpan}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.diagnostics.UnsupportedReason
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
    span: Option[SourceSpan] = None,
    reason: Option[UnsupportedReason] = None
) derives ReadWriter

/** Conversion failure that remains an [[IllegalArgumentException]] for existing callers: `text` says what fails, its
  * [[MessageText.technical]] form is the exception's message. Failures thrown inside readers state theirs in English,
  * untranslated.
  */
final class ProgrammingConversionException(
    val text: MessageText,
    val error: ProgrammingConversionError
) extends IllegalArgumentException(text.technical) {
  def this(message: String, error: ProgrammingConversionError) = this(MessageText.Untranslated(message), error)
}

object ProgrammingConversionException {
  /** Code without a shared form, for `reason`. */
  def unsupported(reason: UnsupportedReason, line: Option[Int] = None, column: Option[Int] = None): ProgrammingConversionException =
    new ProgrammingConversionException(reason.text, ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct, line, column, reason = Some(reason)))

  /** Code that cannot be read, for `reason`. */
  def unparsable(reason: UnsupportedReason, line: Option[Int] = None, column: Option[Int] = None): ProgrammingConversionException =
    new ProgrammingConversionException(reason.text, ProgrammingConversionError(ProgrammingConversionKind.Unparsable, line, column, reason = Some(reason)))
}
