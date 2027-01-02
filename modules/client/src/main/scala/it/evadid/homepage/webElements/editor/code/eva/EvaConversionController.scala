package it.evadid.homepage.webElements.editor.code.eva

import it.evadid.homepage.control.singletons.PageWorkers
import it.evadid.vm.diagnostics.Diagnostic
import it.evadid.vm.execution.RunnableProgram
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, Python}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.worker.WorkerCommands.ConversionAnalysisRequest
import it.evadid.workbook.interactions.programming.forms.ProgramForms
import it.evadid.core.datastructures.state.{Loadable, LoadableSignals}
import it.evadid.vm.conversion.{ConversionAnalysis, ConversionChange, Consequence, Normalization, ProgramDownload, ProgrammingStateConverter}
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import it.evadid.vm.conversion.project.{ModuleId, TextBasedProgramModule}

/** Language switching of one Eva editor, independent of its DOM.
  *
  * The page's analysis worker analyses what a switch converts ([[analysis]]) for the tabs' `languages`: the answer as
  * a forced commit of the editor's drafts would write it (`forced`, [[EvaCommitControls]]; the answer itself for other
  * editors), so each tab knows before it is chosen whether converting is blocked, lossless or changes something
  * ([[target]]); a newer draft supersedes a pending analysis. A switch first asks the editor to commit its drafts
  * ([[commitRequests]]), then converts the committed answer in a Future; its result is dropped when the answer changed,
  * a newer switch was requested or the editor was unmounted, and a successful one replaces the answer.
  */
final class EvaConversionController(answer: Var[ProgrammingState], forced: Signal[ProgrammingState],
    languages: Signal[Seq[ProgrammingLanguage]], forms: ProgramForms = PageWorkers.programForms) {

  import EvaConversionController.*

  private val request = Var(Option.empty[Request])
  private val lastSwitch = Var(Option.empty[Outcome])
  private val mounted = Var(false)
  private val commits = new EventBus[Unit]

  /** Asks the selected editor to commit its drafts (forced) before a switch converts the answer or a download saves it. */
  val commitRequests: EventStream[Unit] = commits.events

  private val requests: Signal[ConversionAnalysisRequest] = forced.distinct.combineWith(languages.map(_.distinct).distinct)
    .map(ConversionAnalysisRequest(_, _, normalize = true))

  /** The analysis of what switching the current draft converts: pending until it has arrived. */
  val analysis: Signal[Loadable[ConversionAnalysis]] = LoadableSignals.latestOf(requests)(forms.conversion)

  /** The latest analysed answer (as a forced commit writes it) with its analysis ([[LoadableSignals.latest]]), kept
    * while the next one is pending or fails, for the editors' notes.
    */
  val analysed: Signal[Option[Analysed]] =
    LoadableSignals.latest(requests.combineWith(analysis).map((current, status) => current -> status.map(Right(_))))
      .map(latest => latest.value.map(Analysed(latest.from.state, _))).distinct

  /** What switching to `language` does with the answer: pending while the current answer is analysed (every
    * re-analysis included, so the tabs offer only what the current answer converts to), then that analysis; the
    * answer's own language is lossless.
    */
  def target(language: ProgrammingLanguage): Signal[Loadable[Consequence]] =
    analysis.combineWith(answer.signal.map(_.associatedLanguages).distinct).map(targetOf(language, _, _)).distinct


  /** What downloading the answer in `language` does, its drafts committed as [[committed]] does. */
  def download(language: ProgrammingLanguage): Signal[Loadable[Consequence]] =
    requests.combineWith(analysis).map((request, found) => downloadOf(language, found, request.state)).distinct

  /** Whether a requested switch is still converting. */
  val switching: Signal[Boolean] = request.signal.map(_.nonEmpty).distinct

  /** The outcome of the last requested switch, normalization or failed download until the answer changes. */
  val lastOutcome: Signal[Option[Outcome]] = lastSwitch.signal

  /** Why and where the last switch failed, for the editor to mark in its source. */
  val marker: Signal[Option[Diagnostic]] = lastSwitch.signal.map(_.flatMap(failure))

  def error: Option[Diagnostic] = lastSwitch.now().flatMap(failure)

  private def failure(outcome: Outcome): Option[Diagnostic] = outcome match {
    case switched: Switched => switched.result.failure
    case _: Normalized | _: NotDownloaded => None
  }

  /** Records that an editor normalized `source` as `done`, after writing it, for the notices row (decision D4). */
  def normalized(source: ProgrammingState, done: Normalization): Unit =
    if mounted.now() then lastSwitch.set(Some(Normalized(source, done)))

  /** Records what saving `source` as a download did, for the notices row: why nothing was saved, or that it was, which
    * ends an earlier failure's notice.
    */
  def downloaded(source: ProgrammingState, failure: Option[MessageText]): Unit =
    if mounted.now() then lastSwitch.update(last => failure.map(NotDownloaded(source, _)).orElse(last.filter {
      case _: NotDownloaded => false
      case _ => true
    }))

  /** The answer once the editor's drafts are committed as a forced commit commits them (drafts that cannot commit stay
    * behind): what a switch converts and a download saves, read after the current transaction.
    */
  def committed(): Future[ProgrammingState] = {
    commits.emit(())
    Future.unit.map(_ => answer.now())
  }

  /** Converts the answer to `tab`'s language; the converted answer then selects that tab's editor. The editor's
    * drafts are committed first, up to unreadable statements (drafts that cannot commit stay behind); the answer
    * converts once that commit is written, after the current transaction. The request is registered after the commit
    * (whose answer change forgets earlier requests), so any later change of the answer cancels the switch. `written` is the
    * answer as the converted program is written to it: by default as the student's own change.
    */
  def switchTo(tab: EvaEditorTab, written: Var[ProgrammingState] = answer): Future[Unit] =
    if answer.now().associatedLanguage == tab.language then {
      request.set(None)
      lastSwitch.set(None)
      Future.unit
    } else {
      val token = Request()
      val committing = committed()
      request.set(Some(token))
      committing.flatMap { source =>
        if !request.now().contains(token) then Future.unit
        else {
          Future(tab.convert(source)).map { outcome =>
            if mounted.now() && request.now().contains(token) && answer.now() == source then {
              // One transaction: no observer sees the switch finished while the answer is still the old one.
              outcome.toOption.foreach(converted => Var.set(lastSwitch -> None, request -> None, written -> converted))
              lastSwitch.set(Some(Switched(source, tab.language, outcome)))
            }
          }
        }
      }
    }

  /** Closes the last switch's notice (its warnings or failure, with the failure's mark in the source). */
  def dismiss(): Unit = lastSwitch.set(None)

  private def forget(): Unit = Var.set(request -> None, lastSwitch -> None)

  /** Binds the controller's lifetime to the editor element: unmounting and answer changes drop pending work. */
  val binders: Seq[Modifier[HtmlElement]] = Seq(
    onMountCallback(_ => mounted.set(true)),
    onUnmountCallback { _ =>
      mounted.set(false)
      forget()
    },
    answer.signal.changes --> (_ => forget()))
}

object EvaConversionController {
  /** What converting an answer with modules of the languages `current` to `language` does, by one `analysis` of it
    * ([[EvaConversionController.target]]): the answer's own languages are lossless.
    */
  def targetOf(language: ProgrammingLanguage, analysis: Loadable[ConversionAnalysis], current: Set[ProgrammingLanguage]): Loadable[Consequence] =
    (analysis, current) match {
      // A language the answer has modules of is shown without converting.
      case (_, current) if current(language) => Loadable.Ready(Consequence.Unchanged)
      case (Loadable.Ready(found), _) => found.targets.get(language).fold[Loadable[Consequence]](Loadable.Pending)(Loadable.Ready(_))
      case (failed: Loadable.Failed, _) => failed
      case (Loadable.Pending, _) => Loadable.Pending
    }

  /** What downloading `state` in `language` does, by one `analysis` of it ([[ProgramDownload.consequence]]). */
  def downloadOf(language: ProgrammingLanguage, analysis: Loadable[ConversionAnalysis], state: ProgrammingState): Loadable[Consequence] = analysis match {
    case Loadable.Ready(found) => ProgramDownload.consequence(state, language, found).fold[Loadable[Consequence]](Loadable.Pending)(Loadable.Ready(_))
    case failed: Loadable.Failed => failed
    case Loadable.Pending => Loadable.Pending
  }

  /** Identifies one requested switch; a newer request supersedes it. */
  private final class Request

  /** What an action on the answer did, which the notices row shows until the answer changes. */
  sealed trait Outcome {
    /** The answer before the action, which the changes' places and quoted code refer to. */
    def source: ProgrammingState

    def code(change: ConversionChange): Option[String] = Analysed(source, ConversionAnalysis(Vector.empty, Map.empty)).code(change)
  }

  /** The commit button's normalization of `source`, `done` ([[Normalization]]). */
  final case class Normalized(source: ProgrammingState, done: Normalization) extends Outcome

  /** A requested download of the answer `source` that saved nothing, and why. */
  final case class NotDownloaded(source: ProgrammingState, reason: MessageText) extends Outcome

  /** A requested switch of the answer `source` to `language` and its `result`. */
  final case class Switched(source: ProgrammingState, language: ProgrammingLanguage, result: PipelineResult[ProgrammingState]) extends Outcome {
    /** What the switch did ([[ProgrammingStateConverter.consequence]]), with the code each change changed in `source`. */
    lazy val consequence: Consequence = ProgrammingStateConverter.consequence(source, result)
  }

  /** An analysed answer (as a switch converts it, after the forced commit) and its [[ConversionAnalysis]]. */
  final case class Analysed(state: ProgrammingState, analysis: ConversionAnalysis) {
    /** What running changes: a Python program runs as written, any other as its Python conversion
      * ([[it.evadid.vm.analysis.ProgramAnalysis.python]]), so what that conversion changes, or what reading changes
      * where Python is not analysed.
      */
    def running: Vector[ConversionChange] =
      if RunnableProgram.runsAsWritten(state) then Vector.empty
      else analysis.targets.get(Python) match {
        case Some(Consequence.Changes(found)) => found
        case Some(_) => Vector.empty
        case None => analysis.reading
      }

    /** The code `change` changes as the analysed answer has it: its first line, trimmed and shortened to
      * [[quotedLength]] characters; `None` where it is not located in a module of the answer.
      */
    def code(change: ConversionChange): Option[String] =
      change.location.flatMap(at => analysedModule(at.module)
          .filter(found => at.span.end <= found.text.length).map(found => at.span.text(found.text)))
        .flatMap(_.linesIterator.map(_.trim).find(_.nonEmpty))
        .map(first => if first.length <= quotedLength then first else first.take(quotedLength - 1) + "…")

    /** The module of a Java or Python answer that the editor's module `module` was analysed as, with its text, which the
      * analysis's locations in that module refer to: the module of that id, else the answer's only module (the forced
      * commit renamed it); `None` for another answer.
      */
    def analysedModule(module: ModuleId): Option[TextBasedProgramModule] =
      state match {
        case value: ProgrammingStateTextBased => value.modules.find(_.id == module).orElse(value.modules match {
          case Vector(only) => Some(only)
          case _ => None
        })
        case _ => None
      }
  }

  /** The most characters of code a listed change quotes ([[Analysed.code]]). */
  val quotedLength: Int = 40
}
