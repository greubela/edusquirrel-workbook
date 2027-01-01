package it.evadid.vm.diagnostics

import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.conversion.layer.{BehaviorDifferenceId, Messages, PatternId}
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
  /** Code that is read, but whose behavior the shared program model cannot represent, for `reason`. */
  @key("unsupported") case Unsupported(reason: UnsupportedReason)
  /** A call or attribute that neither the program nor a known dependency defines. */
  @key("unknown-name") case UnknownName
  /** A name declared again while one of its name is in scope: a Java local, which Java rejects, or a class a draft names
    * like another class, which holds the draft back.
    */
  @key("redeclared") case Redeclared
  /** A function or method defined again under its name (with the same parameter types, where those tell overloads
    * apart): the later definition replaces the earlier one.
    */
  @key("redefined") case Redefined
  /** An automatic transformation: a step applied `pattern`, whose change is `relevant` or not
    * ([[it.evadid.vm.conversion.layer.PatternInfo.relevant]]).
    */
  @key("applied-pattern") case AppliedPattern(pattern: PatternId, relevant: Boolean)
  /** A supported construct that computes otherwise than the language as written
    * ([[it.evadid.vm.conversion.layer.BehaviorDifference]]), `silent` or not; no change of the program.
    */
  @key("behavior-difference") case BehaviorDifference(difference: BehaviorDifferenceId, silent: Boolean)
  /** Something of the input a step's output cannot hold (what a written language cannot express): the output behaves
    * differently.
    */
  @key("loss") case Loss
  /** Any other message of a step, such as a failure that is no property of the code. */
  @key("notice") case Notice
  /** Where a run of the program stopped with an error, as its traceback names it. */
  @key("runtime-error") case RuntimeError
  /** Code that breaks a rule of style or risk ([[CodeSmell]]): it runs, but reads worse or may behave unexpectedly. */
  @key("code-smell") case CodeSmell(rule: it.evadid.vm.diagnostics.CodeSmell)

  /** Whether it changes the program: every kind but patterns without a relevant change and behavior differences. */
  def changesProgram: Boolean = this match {
    case AppliedPattern(_, relevant) => relevant
    case _: BehaviorDifference => false
    case _ => true
  }

  /** Whether it says what converting the program changes: also where it then behaves otherwise, as its target's program
    * behaves as the shared tree computes it.
    */
  def changesConverted: Boolean = this match {
    case BehaviorDifference(_, silent) => !silent
    case _ => changesProgram
  }

  /** Whether it is unsupported code, for whatever reason. */
  def isUnsupported: Boolean = this match {
    case Unsupported(_) => true
    case _ => false
  }
}

/** What is true of a program's code at `location` (none where it names no place): `subject` names the code (a statement
  * by its first line, a call by its dotted path; empty where the message names it), `message` says it in words
  * ([[MessageText]]), `severity` how much it matters. Reading and every pipeline step report them.
  */
final case class Diagnostic(kind: DiagnosticKind, severity: Severity, subject: String, location: Option[CodeLocation], message: MessageText)
  derives ReadWriter {
  /** The message without a language, for logs and technical details ([[MessageText.technical]]). */
  def text: String = message.technical
}

/** The diagnostics with the severity their kind has, decided here, where they arise: unreadable and unsupported code,
  * unknown names and redeclarations are errors, as code that cannot run or convert; a function defined again is a
  * warning, as the program runs with the later one; so are relevant changes, behavior differences and losses. Changes
  * that are not relevant and notices are information, unless a step fails with them ([[failure]]). A run's error is an
  * error. A code smell has the severity its rule gives it ([[codeSmell]]).
  */
object Diagnostic {
  /** `subject`, a statement the grammar cannot read. */
  def unreadable(subject: String, location: Option[CodeLocation]): Diagnostic =
    Diagnostic(DiagnosticKind.Unreadable, Severity.Error, subject, location, Messages("Unreadable", Messages.code(subject)))

  /** `subject`, code without a shared form, for `reason`. */
  def unsupported(subject: String, location: Option[CodeLocation], reason: UnsupportedReason): Diagnostic =
    Diagnostic(DiagnosticKind.Unsupported(reason), Severity.Error, subject, location,
      Messages("Unsupported", Messages.code(subject), Messages.text(reason.text)))

  /** `subject`, the dotted path of a call or attribute nothing defines. */
  def unknownName(subject: String, location: Option[CodeLocation]): Diagnostic =
    Diagnostic(DiagnosticKind.UnknownName, Severity.Error, subject, location, Messages("UnknownName", Messages.code(subject)))

  /** `subject`, a Java local declared again. */
  def redeclared(subject: String, location: Option[CodeLocation]): Diagnostic =
    Diagnostic(DiagnosticKind.Redeclared, Severity.Error, subject, location, Messages("Redeclared", Messages.code(subject), Messages.code(subject)))

  /** `subject`, a statement of an editor's draft the grammar cannot read: the draft stays uncommitted. */
  def unreadableDraft(subject: String, location: Option[CodeLocation]): Diagnostic =
    Diagnostic(DiagnosticKind.Unreadable, Severity.Error, subject, location, Messages("DraftUnreadable"))

  /** `subject`, the name of a class a draft defines beside another class of that name: the draft stays uncommitted until
    * the class is renamed.
    */
  def classNameTaken(subject: String, location: Option[CodeLocation]): Diagnostic =
    Diagnostic(DiagnosticKind.Redeclared, Severity.Error, subject, location, Messages("ClassNameTaken", Messages.code(subject)))

  /** `subject`, a function or method defined again: the program runs with the later definition. */
  def redefined(subject: String, location: Option[CodeLocation]): Diagnostic =
    Diagnostic(DiagnosticKind.Redefined, Severity.Warning, subject, location, Messages("Redefined", Messages.code(subject)))

  /** A step applied `pattern` (relevant: a warning) to the code at `location`, as `message` says. */
  def appliedPattern(pattern: PatternId, relevant: Boolean, location: Option[CodeLocation], message: MessageText): Diagnostic =
    Diagnostic(DiagnosticKind.AppliedPattern(pattern, relevant), if relevant then Severity.Warning else Severity.Info, "", location, message)

  /** The code at `location` computes otherwise than its language, as `message` says: a warning. */
  def behaviorDifference(difference: BehaviorDifferenceId, silent: Boolean, location: Option[CodeLocation], message: MessageText): Diagnostic =
    Diagnostic(DiagnosticKind.BehaviorDifference(difference, silent), Severity.Warning, "", location, message)

  /** What a step's output cannot hold, as `message` says: a warning. */
  def loss(message: MessageText, location: Option[CodeLocation] = None): Diagnostic =
    Diagnostic(DiagnosticKind.Loss, Severity.Warning, "", location, message)

  /** Any other message of a step: information. */
  def notice(message: MessageText, location: Option[CodeLocation] = None): Diagnostic =
    Diagnostic(DiagnosticKind.Notice, Severity.Info, "", location, message)

  /** A run stopped with an error at `location`, as `message` says: an error. */
  def runtimeError(message: MessageText, location: Option[CodeLocation]): Diagnostic =
    Diagnostic(DiagnosticKind.RuntimeError, Severity.Error, "", location, message)

  /** `subject` at `location` breaks `rule`, as `message` says, with the `severity` the rule gives it. */
  def codeSmell(rule: CodeSmell, severity: Severity, message: MessageText, subject: String = "",
      location: Option[CodeLocation] = None): Diagnostic =
    Diagnostic(DiagnosticKind.CodeSmell(rule), severity, subject, location, message)

  /** Why a step fails, as `message` says: an error of `kind` ([[DiagnosticKind.Unreadable]], [[DiagnosticKind.Unsupported]]
    * or, for a failure that is no property of the code, [[DiagnosticKind.Notice]]).
    */
  def failure(kind: DiagnosticKind, message: MessageText, location: Option[CodeLocation] = None): Diagnostic =
    Diagnostic(kind, Severity.Error, "", location, message)
}
