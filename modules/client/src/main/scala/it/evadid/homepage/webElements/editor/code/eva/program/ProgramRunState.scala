package it.evadid.homepage.webElements.editor.code.eva.program

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import it.evadid.core.datastructures.state.LoadableSignals
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.eva.{EvaConversionTexts, EvaEditorLabels}
import it.evadid.workbook.interactions.programming.forms.ProgramForms
import it.evadid.core.datastructures.state.Loadable
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.{Consequence, ConversionChange}
import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind}
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.state.ProgrammingState
import java.util.UUID

/** Whether a run can run what it executes: the answer as a forced commit of the editor's drafts writes it ([[of]]),
  * as facts, not words: Run, the main methods' green flags and
  * [[it.evadid.homepage.webElements.editor.code.eva.EvaEditorContext.runMain]] show it as one [[ProgramRunState.Shown]]
  * ([[ProgramRunState.shown]]), whose buttons bind it through [[ProgramRunState.entry]].
  */
enum ProgramRunState {
  /** What a run executes is still computed or analysed: disabled, without a reason. */
  case Pending
  /** It runs: it stops at the errors `stops` when it reaches them (decision D7 of docs/architecture/messages.md), and `running` is
    * what running changes (converting to Python).
    */
  case Runnable(stops: Vector[Diagnostic], running: Consequence)
  /** It cannot run (disabled, greyed out), `why`. */
  case Blocked(why: ProgramRunState.Why)

  def runnable: Boolean = this match {
    case Runnable(_, _) => true
    case _ => false
  }
}

object ProgramRunState {
  /** Why nothing of a program can run. */
  enum Why {
    /** A forced commit leaves drafts of these definitions, which the run would not execute. */
    case DraftsLeft(definitions: Seq[String])
    /** The program has no Python form for these errors: source that cannot be read or has no shared form. */
    case Errors(found: Vector[Diagnostic])
    /** The program has no Python form, or its analysis failed, for `reason` (no place to name). */
    case Unavailable(reason: String)
  }

  /** A run state as its entries show it: whether they run, the `warning` they carry (the errors a run stops at, then
    * what running changes) and the `reason` they cannot run.
    */
  final case class Shown(runnable: Boolean, warning: Option[String], reason: Option[String]) {
    /** A run entry's description: why it cannot run, or what running changes. */
    def explanation: Option[String] = reason.orElse(warning)

    /** A run entry's tooltip: why it cannot run, else what running changes, led by the action `label` unless the
      * entry shows it as text (`labelShown`); an entry without either reads `label`.
      */
    def title(label: String, labelShown: Boolean): String =
      reason.getOrElse(if labelShown then warning.getOrElse(label) else (label +: warning.toSeq).mkString("\n"))
  }

  object Shown {
    /** Runnable without a warning, e.g. an editor outside Eva. */
    val ready: Shown = Shown(runnable = true, None, None)
  }

  /** A run entry's bindings ([[entry]]): `button` goes on the button, standing where its warning icon is to appear among
    * its children; `description` is the hidden accessible description `button` points at (`aria-describedby`), placed
    * inside a button named by `aria-label`, else beside it.
    */
  final case class Entry(button: Modifier[HtmlElement], description: HtmlElement)

  /** Binds `state` to a run entry, a button running what a run executes: disabled while it cannot run or while `busy`,
    * greyed out then by the shared `run-entry` class, its [[Shown.title]] as tooltip and its [[Shown.explanation]] as
    * accessible description, and the warning icon (classed `warningClass`) while it warns.
    */
  def entry(state: Signal[Shown], label: Signal[String], labelShown: Boolean, warningClass: String,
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
    * leaves (`None` while that commit is computed) and what running it changes (`running`): pending until both are
    * known and `answer` is analysed; blocked while drafts are left, as the run would not execute them, and while
    * `answer` has no Python form, so that nothing of it can run (Python that cannot be read has none); else runnable,
    * stopping at the errors it reaches ([[stopping]], decision D7 of docs/architecture/messages.md).
    */
  def of(answer: Signal[ProgrammingState], left: Signal[Option[Seq[StructurePath]]], running: Signal[Consequence],
      forms: ProgramForms): Signal[ProgramRunState] =
    LoadableSignals.latestOf(answer)(forms.analysis(_)).combineWith(left, running).map {
      case (_, None, _) => Pending
      case (_, Some(paths), _) if paths.nonEmpty => Blocked(Why.DraftsLeft(paths.map(where).filter(_.nonEmpty).distinct))
      case (Loadable.Pending, _, _) => Pending
      case (failed: Loadable.Failed, _, _) => Blocked(Why.Unavailable(failed.message))
      case (Loadable.Ready(analysis), _, changes) => analysis.python.fold(
        reason => {
          val errors = of(analysis, kind => kind == DiagnosticKind.Unreadable || kind.isUnsupported)
          Blocked(if errors.isEmpty then Why.Unavailable(reason) else Why.Errors(errors))
        },
        _ => Runnable(of(analysis, stopping), changes))
    }.distinct

  /** `state` in the display language of `labels`: a blocked run with its heading and one line per item, the errors in
    * the one list format ([[EvaConversionTexts.errors]]); a runnable one warning with the errors it stops at, led by
    * "Stops when reached:", before what running changes, each change quoting the `code` it changes.
    */
  def shown(state: Signal[ProgramRunState], labels: EvaEditorLabels,
      code: Signal[ConversionChange => Option[String]] = Val(_ => None)): Signal[Shown] =
    state.combineWith(code, labels.execution.unavailable, labels.execution.draftsLeft, labels.conversion, labels.execution.stopsAt)
      .map(worded).distinct

  private def worded(state: ProgramRunState, code: ConversionChange => Option[String], unavailable: String, draftsLeft: String,
      conversion: EvaConversionTexts, stopsAt: String): Shown = state match {
    case Pending => Shown(runnable = false, None, None)
    case Blocked(Why.DraftsLeft(definitions)) => Shown(runnable = false, None, Some(listed(draftsLeft, definitions)))
    case Blocked(Why.Errors(found)) => Shown(runnable = false, None, Some(listed(unavailable, conversion.errors(found))))
    case Blocked(Why.Unavailable(reason)) => Shown(runnable = false, None, Some(s"$unavailable ($reason)"))
    case Runnable(stops, running) =>
      val stopping = Option.when(stops.nonEmpty)(listed(stopsAt, conversion.errors(stops)))
      val changing = running match {
        case Consequence.Changes(found) => conversion.running(found, code)
        case _ => None
      }
      val warning = stopping.toSeq ++ changing
      Shown(runnable = true, Option.when(warning.nonEmpty)(warning.mkString("\n\n")), None)
  }

  /** What running changes, given what converting to Python changes (`found`): nothing without changes. */
  def running(found: Vector[ConversionChange]): Consequence =
    if found.isEmpty then Consequence.Unchanged else Consequence.Changes(found)

  /** The errors a run stops at where it reaches them: source it cannot read or run, and names nothing defines. */
  private val stopping: DiagnosticKind => Boolean =
    kind => kind == DiagnosticKind.Unreadable || kind.isUnsupported || kind == DiagnosticKind.UnknownName

  /** `heading` with one line per item. */
  private def listed(heading: String, items: Seq[String]): String = (heading +: items.map("• " + _)).mkString("\n")

  /** Where drafts are left: the definition's name, Python's module code as its module (`__main__`). */
  private def where(path: StructurePath): String =
    if path.label.nonEmpty then path.label else path.definitions.lastOption.fold("")(_.label)

  /** The diagnostics of `kinds` an analysis found, which keep a program from running or stop it. */
  private def of(analysis: ProgramAnalysis, kinds: DiagnosticKind => Boolean): Vector[Diagnostic] =
    analysis.diagnostics.filter(diagnostic => kinds(diagnostic.kind)).toVector
}
