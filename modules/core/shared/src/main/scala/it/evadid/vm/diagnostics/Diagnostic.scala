package it.evadid.vm.diagnostics

import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.conversion.layer.Messages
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

/** What is true of a program's code at `location` (none where it names no place): `subject` names the code (a statement
  * by its first line, a call by its dotted path), `message` says it in words ([[MessageText]]), `severity` how much it
  * matters.
  */
final case class Diagnostic(kind: DiagnosticKind, severity: Severity, subject: String, location: Option[CodeLocation], message: MessageText)
  derives ReadWriter

/** The diagnostics reading finds, each with the severity its kind has (decision D1: unknown names and redeclarations
  * are errors, as code that cannot run; a function defined again is a warning, as the program runs with the later one).
  */
object Diagnostic {
  /** `subject`, a statement the grammar cannot read. */
  def unreadable(subject: String, location: Option[CodeLocation]): Diagnostic =
    Diagnostic(DiagnosticKind.Unreadable, Severity.Error, subject, location, Messages("Unreadable", Messages.code(subject)))

  /** `subject`, code without a shared form, for `reason`. */
  def unsupported(subject: String, location: Option[CodeLocation], reason: MessageText): Diagnostic =
    Diagnostic(DiagnosticKind.Unsupported, Severity.Error, subject, location,
      Messages("Unsupported", Messages.code(subject), Messages.text(reason)))

  /** `subject`, code without a shared form, for `reason`. */
  def unsupported(subject: String, location: Option[CodeLocation], reason: UnsupportedReason): Diagnostic =
    unsupported(subject, location, reason.text)

  /** `subject`, the dotted path of a call or attribute nothing defines. */
  def unknownName(subject: String, location: Option[CodeLocation]): Diagnostic =
    Diagnostic(DiagnosticKind.UnknownName, Severity.Error, subject, location, Messages("UnknownName", Messages.code(subject)))

  /** `subject`, a Java local declared again. */
  def redeclared(subject: String, location: Option[CodeLocation]): Diagnostic =
    Diagnostic(DiagnosticKind.Redeclared, Severity.Error, subject, location, Messages("Redeclared", Messages.code(subject), Messages.code(subject)))

  /** `subject`, a function or method defined again: the program runs with the later definition. */
  def redefined(subject: String, location: Option[CodeLocation]): Diagnostic =
    Diagnostic(DiagnosticKind.Redefined, Severity.Warning, subject, location, Messages("Redefined", Messages.code(subject)))
}
