package it.evadid.vm.code.errors

import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.diagnostics.{CodeLocation, Diagnostic, DiagnosticKind, UnsupportedReason}

/** A conversion that fails, as an [[IllegalArgumentException]] for the readers and writers that throw it: `diagnostic`
  * says why (its kind: unreadable or unsupported code, or a notice for a failure that is no property of the code), its
  * [[MessageText.technical]] form is the exception's message. Unknown `toLanguage` targets use
  * [[UnsupportedOperationException]] instead.
  */
final class ProgrammingConversionException(val diagnostic: Diagnostic) extends IllegalArgumentException(diagnostic.text) {
  /** What fails, in words. */
  def text: MessageText = diagnostic.message
}

object ProgrammingConversionException {
  /** Code without a shared form, for `reason`. */
  def unsupported(reason: UnsupportedReason, location: Option[CodeLocation] = None): ProgrammingConversionException =
    ProgrammingConversionException(Diagnostic.failure(DiagnosticKind.Unsupported(reason), reason.text, location))

  /** Code that cannot be read, for `reason`. */
  def unparsable(reason: UnsupportedReason, location: Option[CodeLocation] = None): ProgrammingConversionException =
    ProgrammingConversionException(Diagnostic.failure(DiagnosticKind.Unreadable, reason.text, location))

  /** A failure that is no property of the code (a program the step cannot take), stated in English. */
  def technical(message: String): ProgrammingConversionException =
    ProgrammingConversionException(Diagnostic.failure(DiagnosticKind.Notice, MessageText.Untranslated(message)))
}
