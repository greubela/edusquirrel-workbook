package it.evadid.vm.diagnostics

import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.conversion.UnsupportedReason
import it.evadid.vm.conversion.layer.{Messages, SourceLines, SourceSpan}
import upickle.default.ReadWriter
import upickle.implicits.key

/** How much a [[Diagnostic]] matters, decided where it arises, never by a view
  * ([messages](../../../../../../../../../docs/architecture/messages.md#model)).
  */
enum Severity derives ReadWriter {
  /** The code does not run and does not convert. */
  @key("error") case Error
  /** The code runs, but differently than a reader might expect. */
  @key("warning") case Warning
  /** Neither: something worth knowing about the code. */
  @key("info") case Info
}

/** What a [[Diagnostic]] says of the code. */
enum DiagnosticKind derives ReadWriter {
  /** A statement the grammar cannot read; it is kept as text. */
  @key("unreadable") case Unreadable
  /** Code that is read, but whose behavior the shared program model cannot represent. */
  @key("unsupported") case Unsupported
  /** A call or attribute that neither the program nor a known dependency defines. */
  @key("unknown-name") case UnknownName
  /** A Java local declared again while one of its name is in scope, which Java rejects. */
  @key("redeclared") case Redeclared
  /** A function or method defined again under its name (with the same parameter types, where those tell overloads
    * apart): the later definition replaces the earlier one.
    */
  @key("redefined") case Redefined
}

/** Lines and columns of a program text, 1-based, from `startLine`:`startColumn` to `endLine`:`endColumn` (end
  * exclusive).
  */
final case class TextRange(startLine: Int, startColumn: Int, endLine: Int, endColumn: Int) derives ReadWriter {
  /** Whether the range names a place: [[TextRange.unplaced]] does not. */
  def placed: Boolean = startLine > 0
}

object TextRange {
  /** No place: a failure that names no line (e.g. a conversion of several modules). */
  val unplaced: TextRange = TextRange(0, 0, 0, 0)

  /** The lines and columns of `span` in `text`. */
  def of(text: String, span: SourceSpan): TextRange = {
    val lines = SourceLines(text)
    TextRange(lines.line(span.start), lines.column(span.start), lines.line(span.end), lines.column(span.end))
  }
}

/** What is true of a program's code at `location` of its text: `subject` names the code (a statement by its first line,
  * a call by its dotted path), `message` says it in words ([[MessageText]]), `severity` how much it matters.
  */
final case class Diagnostic(kind: DiagnosticKind, severity: Severity, subject: String, location: TextRange, message: MessageText)
  derives ReadWriter

/** The diagnostics reading finds, each with the severity its kind has (decision D1: unknown names and redeclarations
  * are errors, as code that cannot run; a function defined again is a warning, as the program runs with the later one).
  */
object Diagnostic {
  /** `subject`, a statement the grammar cannot read. */
  def unreadable(subject: String, location: TextRange): Diagnostic =
    Diagnostic(DiagnosticKind.Unreadable, Severity.Error, subject, location, Messages("Unreadable", Messages.code(subject)))

  /** `subject`, code without a shared form, for `reason`. */
  def unsupported(subject: String, location: TextRange, reason: MessageText): Diagnostic =
    Diagnostic(DiagnosticKind.Unsupported, Severity.Error, subject, location,
      Messages("Unsupported", Messages.code(subject), Messages.text(reason)))

  /** `subject`, code without a shared form, for the reason reading `stated` (in English, [[UnsupportedReason.text]]);
    * for no particular reason where it stated none.
    */
  def unsupported(subject: String, location: TextRange, stated: String): Diagnostic =
    unsupported(subject, location, if stated.isEmpty then Messages("ReasonUnknown") else UnsupportedReason.text(stated))

  /** `subject`, the dotted path of a call or attribute nothing defines. */
  def unknownName(subject: String, location: TextRange): Diagnostic =
    Diagnostic(DiagnosticKind.UnknownName, Severity.Error, subject, location, Messages("UnknownName", Messages.code(subject)))

  /** `subject`, a Java local declared again. */
  def redeclared(subject: String, location: TextRange): Diagnostic =
    Diagnostic(DiagnosticKind.Redeclared, Severity.Error, subject, location, Messages("Redeclared", Messages.code(subject), Messages.code(subject)))

  /** `subject`, a function or method defined again: the program runs with the later definition. */
  def redefined(subject: String, location: TextRange): Diagnostic =
    Diagnostic(DiagnosticKind.Redefined, Severity.Warning, subject, location, Messages("Redefined", Messages.code(subject)))
}
