package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.distribution.commandTypes.WorkerCommands.ConversionAnalysisRequest
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer.Status
import it.evadid.vm.conversion.{ConversionAnalysis, TargetConversion}
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateInternalRepresentation}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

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
    languages: Signal[Seq[ProgrammingLanguage]], analyzer: ProgramAnalyzer = ProgramAnalyzer.shared) {
  import EvaConversionController.*

  private val request = Var(Option.empty[Request])
  private val lastSwitch = Var(Option.empty[PipelineResult[ProgrammingState]])
  private val mounted = Var(false)
  private val commits = new EventBus[Unit]

  /** Asks the selected editor to commit its drafts (forced) before a switch converts the answer. */
  val commitRequests: EventStream[Unit] = commits.events

  private val requests: Signal[ConversionAnalysisRequest] = forced.distinct.combineWith(languages.map(_.distinct).distinct)
    .map(ConversionAnalysisRequest(_, _))

  /** The analysis of what switching the current draft converts: pending until it has arrived. */
  val analysis: Signal[Status[ConversionAnalysis]] = analyzer.conversionStatusOf(requests)

  /** The latest analysed answer (as a forced commit writes it) with its analysis, kept while the next one is pending,
    * for the editors' notes.
    */
  val analysed: Signal[Option[Analysed]] =
    ProgramAnalyzer.latest(analysis.combineWith(requests).map[Status[Analysed]] {
      case (Status.Ready(result), current) => Status.Ready(Analysed(current.state, result))
      case (Status.Failed(reason), _) => Status.Failed(reason)
      case _ => Status.Pending
    }, Option.empty[Analysed])(Some(_)).distinct

  /** [[analysis]], keeping the last result while a newer one is pending: only the first analysis gates the tabs. A
    * commit caused by pressing a tab (e.g. Snap's pending input, written when its field loses focus) therefore does not
    * disable that tab before the click completes.
    */
  private val settled: Signal[Status[ConversionAnalysis]] =
    analysis.scanLeft(identity)((last, next) => if next == Status.Pending then last else next)

  /** What switching to `language` does with the answer: pending until first analysed, then the latest analysis; the
    * answer's own language is lossless.
    */
  def target(language: ProgrammingLanguage): Signal[Status[TargetConversion]] =
    settled.combineWith(answer.signal.map(_.associatedLanguage).distinct).map[Status[TargetConversion]] {
      case (_, current) if current == language => Status.Ready(TargetConversion.Lossless)
      case (Status.Ready(found), _) => found.targets.get(language).fold[Status[TargetConversion]](Status.Pending)(Status.Ready(_))
      case (Status.Failed(reason), _) => Status.Failed(reason)
      case (Status.Pending, _) => Status.Pending
    }.distinct

  /** The outcome of the last requested switch until the answer changes. */
  val lastOutcome: Signal[Option[PipelineResult[ProgrammingState]]] = lastSwitch.signal

  /** Why and where the last switch failed, for the editor to mark in its source. */
  val marker: Signal[Option[EvaConversionFailure]] = lastSwitch.signal.map(_.flatMap(EvaConversionFailure.of))

  def error: Option[EvaConversionFailure] = lastSwitch.now().flatMap(EvaConversionFailure.of)

  /** Converts the answer to `tab`'s language; the converted answer then selects that tab's editor. The editor's
    * drafts are committed first, up to unreadable statements (drafts that cannot commit stay behind); the answer
    * converts once that commit is written, after the current transaction. The request is registered after the commit
    * (whose answer change forgets earlier requests), so any later change of the answer cancels the switch.
    */
  def switchTo(tab: EvaEditorTab): Future[Unit] =
    if answer.now().associatedLanguage == tab.language then {
      request.set(None)
      lastSwitch.set(None)
      Future.unit
    } else {
      val token = Request()
      commits.emit(())
      request.set(Some(token))
      Future.unit.flatMap { _ =>
        if !request.now().contains(token) then Future.unit
        else {
          val source = answer.now()
          Future(tab.convert(source)).map { outcome =>
            if mounted.now() && request.now().contains(token) && answer.now() == source then {
              outcome.toOption.foreach { converted =>
                lastSwitch.set(None)
                request.set(None)
                answer.set(converted)
              }
              lastSwitch.set(Some(outcome))
            }
          }
        }
      }
    }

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
  /** Identifies one requested switch; a newer request supersedes it. */
  private final class Request

  /** An analysed answer (as a switch converts it, after the forced commit) and its [[ConversionAnalysis]]. */
  final case class Analysed(state: ProgrammingState, analysis: ConversionAnalysis) {
    /** The program text the analysis's locations refer to: the text of a Java or Python answer. */
    def text: Option[String] = state match {
      case value: ProgrammingStateInternalRepresentation => Some(value.text)
      case _ => None
    }
  }
}
