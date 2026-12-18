package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorLabels
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer.Status
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.diagnostics.DiagnosticKind
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.state.ProgrammingState
import java.util.UUID

/** Whether a run can run what it executes: the answer as a forced commit of the editor's drafts writes it ([[of]]).
  * Every run entry shows the one state Eva derives: Run, the main methods' green flags and
  * [[it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorContext.runMain]]; their buttons bind it through
  * [[ProgramRunState.entry]].
  */
enum ProgramRunState {
  /** What a run executes is still computed or analysed: disabled, without a reason. */
  case Pending
  /** It runs; `changes` lists the errors it stops at when it reaches them and what running changes (converting to
    * Python).
    */
  case Runnable(changes: Option[String])
  /** It cannot run (disabled, greyed out): `why`. */
  case Blocked(why: String)

  def runnable: Boolean = this match {
    case Runnable(_) => true
    case _ => false
  }

  def warning: Option[String] = this match {
    case Runnable(found) => found
    case _ => None
  }

  def reason: Option[String] = this match {
    case Blocked(found) => Some(found)
    case _ => None
  }

  /** A run entry's description: why it cannot run, or what running changes. */
  def explanation: Option[String] = reason.orElse(warning)

  /** A run entry's tooltip: why it cannot run, else what running changes, led by the action `label` unless the
    * entry shows it as text (`labelShown`); an entry without either reads `label`.
    */
  def title(label: String, labelShown: Boolean): String =
    reason.getOrElse(if labelShown then warning.getOrElse(label) else (label +: warning.toSeq).mkString("\n"))
}

object ProgramRunState {
  /** A run entry's bindings ([[entry]]): `button` goes on the button, standing where its warning icon is to appear among
    * its children; `description` is the hidden accessible description `button` points at (`aria-describedby`), placed
    * inside a button named by `aria-label`, else beside it.
    */
  final case class Entry(button: Modifier[HtmlElement], description: HtmlElement)

  /** Binds `state` to a run entry, a button running what a run executes: disabled while it cannot run or while `busy`,
    * greyed out then by the shared `run-entry` class, its [[ProgramRunState.title]] as tooltip and its
    * [[ProgramRunState.explanation]] as accessible description, and the warning icon (classed `warningClass`) while
    * running changes code.
    */
  def entry(state: Signal[ProgramRunState], label: Signal[String], labelShown: Boolean, warningClass: String,
      busy: Signal[Boolean] = Val(false)): Entry = {
    val descriptionId = s"run-entry-${UUID.randomUUID()}"
    Entry(
      Seq(cls := "run-entry",
        child.maybe <-- state.map(_.warning.nonEmpty).distinct.map(Option.when(_)(UiIcon.Warning.element.amend(cls := warningClass))),
        title <-- state.combineWith(label).map((value, text) => value.title(text, labelShown)),
        aria.describedBy := descriptionId,
        disabled <-- state.combineWith(busy).map((value, waiting) => waiting || !value.runnable)),
      span(idAttr := descriptionId, cls := "sr-only", child.text <-- state.map(_.explanation.getOrElse(""))))
  }

  /** The run state of `answer`, what a run executes, given the definitions whose drafts the forced commit writing it
    * leaves (`None` while that commit is computed) and what running it changes (`warning`): pending until both are known and
    * `answer` is analysed; blocked while drafts are left, as the run would not execute them, and while `answer` has no
    * Python form, so that nothing of it can run (Python that cannot be read has none); else runnable, warning with the
    * errors the run stops at when it reaches them ([[stopping]], decision D7 of docs/messages.md) before what running
    * changes.
    */
  def of(answer: Signal[ProgrammingState], left: Signal[Option[Seq[StructurePath]]], warning: Signal[Option[String]],
      analyzer: ProgramAnalyzer, labels: EvaEditorLabels): Signal[ProgramRunState] =
    analyzer.statusOf(answer).combineWith(left, warning, labels.execution.unavailable, labels.execution.draftsLeft,
      labels.messages, labels.conversion, labels.execution.stopsAt).map {
      case (_, None, _, _, _, _, _, _) => Pending
      case (_, Some(paths), _, _, draftsLeft, _, _, _) if paths.nonEmpty => Blocked(listed(draftsLeft, paths.map(where).filter(_.nonEmpty).distinct))
      case (Status.Pending, _, _, _, _, _, _, _) => Pending
      case (Status.Failed(reason), _, _, unavailable, _, _, _, _) => Blocked(s"$unavailable ($reason)")
      case (Status.Ready(analysis), _, found, unavailable, _, texts, conversion, stopsAt) => analysis.python.fold(
        reason => Blocked(located(analysis, Set(DiagnosticKind.Unreadable, DiagnosticKind.Unsupported), texts, conversion.line)
          .fold(s"$unavailable ($reason)")(listed(unavailable, _))),
        _ => {
          val stops = located(analysis, stopping, texts, conversion.line).map(listed(stopsAt, _))
          Runnable(Option.when(stops.nonEmpty || found.nonEmpty)((stops.toSeq ++ found).mkString("\n\n")))
        })
    }.distinct

  /** The errors a run stops at where it reaches them: source it cannot read or run, and names nothing defines. */
  private val stopping: Set[DiagnosticKind] = Set(DiagnosticKind.Unreadable, DiagnosticKind.Unsupported, DiagnosticKind.UnknownName)

  /** `heading` with one line per item. */
  private def listed(heading: String, items: Seq[String]): String = (heading +: items.map("• " + _)).mkString("\n")

  /** Where drafts are left: the definition's name, Python's module code as its module (`__main__`). */
  private def where(path: StructurePath): String =
    if path.label.nonEmpty then path.label else path.definitions.lastOption.fold("")(_.label)

  /** The located source of `kinds` an analysis found, which keeps a program from running: one line per warning, at its
    * line; `None` without such warnings.
    */
  private def located(analysis: ProgramAnalysis, kinds: Set[DiagnosticKind], message: MessageText => String,
      line: String): Option[Seq[String]] = {
    val found = analysis.diagnostics.filter(diagnostic => kinds(diagnostic.kind))
    Option.when(found.nonEmpty)(found.map(diagnostic =>
      s"${line.filledIn(Seq(diagnostic.location.startLine.toString))}: ${message(diagnostic.message)}"))
  }
}
