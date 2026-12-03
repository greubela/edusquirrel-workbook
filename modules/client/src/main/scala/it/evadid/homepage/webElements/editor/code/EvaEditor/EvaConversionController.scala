package it.evadid.homepage.webElements.editor.code.EvaEditor

import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.distribution.commandTypes.WorkerCommands.ConversionAnalysisRequest
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer.Status
import it.evadid.vm.conversion.{ConversionAnalysis, TargetConversion}
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.vm.editing.commits.CommitSize
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateInternalRepresentation}
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Language switching of one Eva editor, independent of its DOM.
  *
  * The page's analysis worker analyses what a switch converts ([[analysis]]) for the tabs' `languages`, so each tab
  * knows before it is chosen whether converting is blocked, lossless or changes something ([[target]]); a newer
  * draft supersedes a pending analysis. A switch converts in a Future; its result is dropped when the draft changed,
  * a newer switch was requested or the editor was unmounted, and a successful one is passed to `commit`.
  */
final class EvaConversionController(draft: Var[ProgrammingState], commit: ProgrammingState => Unit, environment: ProgrammingEnvironment,
    humanLanguage: Signal[HumanLanguage], languages: Signal[Seq[ProgrammingLanguage]], analyzer: ProgramAnalyzer = ProgramAnalyzer.shared) {
  import EvaConversionController.*

  /** The page's language, in which converted programs spell the exercise's dictionary names. */
  private val human = Var[HumanLanguage](English)
  private val request = Var(Option.empty[Request])
  private val lastSwitch = Var(Option.empty[PipelineResult[ProgrammingState]])
  private val mounted = Var(false)

  private val requests: Signal[ConversionAnalysisRequest] = draft.signal.map(converted).distinct.combineWith(languages.map(_.distinct).distinct)
    .map(ConversionAnalysisRequest(_, _))

  /** The analysis of what switching the current draft converts: pending until it has arrived. */
  val analysis: Signal[Status[ConversionAnalysis]] = analyzer.conversionStatusOf(requests)

  /** The latest analysed draft with its analysis, kept while the next one is pending, for the editors' notes. */
  val analysed: Signal[Option[Analysed]] =
    ProgramAnalyzer.latest(analysis.combineWith(requests).map[Status[Analysed]] {
      case (Status.Ready(result), current) => Status.Ready(Analysed(current.state, result))
      case (Status.Failed(reason), _) => Status.Failed(reason)
      case _ => Status.Pending
    }, Option.empty[Analysed])(Some(_)).distinct

  /** What switching to `language` does with the current draft: pending until analysed; the draft's own language is
    * lossless.
    */
  def target(language: ProgrammingLanguage): Signal[Status[TargetConversion]] =
    analysis.combineWith(draft.signal.map(_.associatedLanguage).distinct).map[Status[TargetConversion]] {
      case (_, current) if current == language => Status.Ready(TargetConversion.Lossless)
      case (Status.Ready(found), _) => found.targets.get(language).fold[Status[TargetConversion]](Status.Pending)(Status.Ready(_))
      case (Status.Failed(reason), _) => Status.Failed(reason)
      case (Status.Pending, _) => Status.Pending
    }.distinct

  /** The outcome of the last requested switch until the draft changes. */
  val lastOutcome: Signal[Option[PipelineResult[ProgrammingState]]] = lastSwitch.signal

  /** Why and where the last switch failed, for the editor to mark in its source. */
  val marker: Signal[Option[EvaConversionFailure]] = lastSwitch.signal.map(_.flatMap(EvaConversionFailure.of))

  def error: Option[EvaConversionFailure] = lastSwitch.now().flatMap(EvaConversionFailure.of)

  /** Converts the draft to `tab`'s language; the converted answer then selects that tab's editor. */
  def switchTo(tab: EvaEditorTab): Future[Unit] =
    if draft.now().associatedLanguage == tab.language then {
      request.set(None)
      lastSwitch.set(None)
      Future.unit
    } else {
      // What the editor shows converts, up to unreadable statements; changes that cannot commit stay behind. The
      // converted answer replaces the draft, so the commit is not written first (inside a transaction it would land
      // only after this check and look like a newer draft).
      val shown = draft.now()
      val source = converted(shown)
      val token = Request()
      val language = human.now()
      request.set(Some(token))
      Future(tab.convert(source, environment, language)).map { outcome =>
        if mounted.now() && request.now().contains(token) && draft.now() == shown then {
          outcome.toOption.foreach { converted =>
            lastSwitch.set(None)
            request.set(None)
            commit(converted)
          }
          lastSwitch.set(Some(outcome))
        }
      }
    }

  private def forget(): Unit = Var.set(request -> None, lastSwitch -> None)

  /** Binds the controller's lifetime to the editor element: unmounting and draft changes drop pending work. */
  val binders: Seq[Modifier[HtmlElement]] = Seq(
    onMountCallback(_ => mounted.set(true)),
    humanLanguage --> human.writer,
    onUnmountCallback { _ =>
      mounted.set(false)
      forget()
    },
    draft.signal.changes --> (_ => forget()))
}

object EvaConversionController {
  /** Identifies one requested switch; a newer request supersedes it. */
  private final class Request

  /** What a switch converts: the draft with its uncommitted changes up to unreadable statements committed. */
  def converted(shown: ProgrammingState): ProgrammingState = ProgrammingState.committed(shown, CommitSize.Unreadable)

  /** An analysed draft (as a switch converts it) and its [[ConversionAnalysis]]. */
  final case class Analysed(state: ProgrammingState, analysis: ConversionAnalysis) {
    /** The program text the analysis's locations refer to: the text of a Java or Python draft. */
    def text: Option[String] = state match {
      case value: ProgrammingStateInternalRepresentation => Some(value.text)
      case _ => None
    }
  }
}
