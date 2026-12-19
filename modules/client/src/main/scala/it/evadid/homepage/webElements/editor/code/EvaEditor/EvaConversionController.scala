package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, Python}
import it.evadid.distribution.commandTypes.WorkerCommands.ConversionAnalysisRequest
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer.Status
import it.evadid.vm.conversion.{ConversionAnalysis, ConversionChange, Consequence, Normalization, ProgrammingStateConverter}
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
    languages: Signal[Seq[ProgrammingLanguage]], analyzer: ProgramAnalyzer = ProgramAnalyzer.shared) {

  import EvaConversionController.*

  private val request = Var(Option.empty[Request])
  private val lastSwitch = Var(Option.empty[Outcome])
  private val mounted = Var(false)
  private val commits = new EventBus[Unit]

  /** Asks the selected editor to commit its drafts (forced) before a switch converts the answer. */
  val commitRequests: EventStream[Unit] = commits.events

  private val requests: Signal[ConversionAnalysisRequest] = forced.distinct.combineWith(languages.map(_.distinct).distinct)
    .map(ConversionAnalysisRequest(_, _, normalize = true))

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

  /** What switching to `language` does with the answer: pending while the current answer is analysed (every
    * re-analysis included, so the tabs offer only what the current answer converts to), then that analysis; the
    * answer's own language is lossless.
    */
  def target(language: ProgrammingLanguage): Signal[Status[Consequence]] =
    analysis.combineWith(answer.signal.map(_.associatedLanguages).distinct).map(targetOf(language, _, _)).distinct


  /** Whether a requested switch is still converting. */
  val switching: Signal[Boolean] = request.signal.map(_.nonEmpty).distinct

  /** The outcome of the last requested switch or normalization until the answer changes. */
  val lastOutcome: Signal[Option[Outcome]] = lastSwitch.signal

  /** Why and where the last switch failed, for the editor to mark in its source. */
  val marker: Signal[Option[EvaConversionFailure]] = lastSwitch.signal.map(_.flatMap(failure))

  def error: Option[EvaConversionFailure] = lastSwitch.now().flatMap(failure)

  private def failure(outcome: Outcome): Option[EvaConversionFailure] = outcome match {
    case switched: Switched => EvaConversionFailure.of(switched.result)
    case _: Normalized => None
  }

  /** Records that an editor normalized `source` as `done`, after writing it, for the notices row (decision D4). */
  def normalized(source: ProgrammingState, done: Normalization): Unit =
    if mounted.now() then lastSwitch.set(Some(Normalized(source, done)))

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
              // One transaction: no observer sees the switch finished while the answer is still the old one.
              outcome.toOption.foreach(converted => Var.set(lastSwitch -> None, request -> None, answer -> converted))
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
    * ([[EvaConversionController.target]], the workbook's downloads): the answer's own languages are lossless.
    */
  def targetOf(language: ProgrammingLanguage, analysis: Status[ConversionAnalysis], current: Set[ProgrammingLanguage]): Status[Consequence] =
    (analysis, current) match {
      // A language the answer has modules of is shown without converting.
      case (_, current) if current(language) => Status.Ready(Consequence.Unchanged)
      case (Status.Ready(found), _) => found.targets.get(language).fold[Status[Consequence]](Status.Pending)(Status.Ready(_))
      case (Status.Failed(reason), _) => Status.Failed(reason)
      case (Status.Pending, _) => Status.Pending
    }

  /** Identifies one requested switch; a newer request supersedes it. */
  private final class Request

  /** What an action that rewrites the answer did, which the notices row shows until the answer changes. */
  sealed trait Outcome {
    /** The answer before the action, which the changes' places and quoted code refer to. */
    def source: ProgrammingState

    def code(change: ConversionChange): Option[String] = Analysed(source, ConversionAnalysis(Vector.empty, Map.empty)).code(change)
  }

  /** The commit button's normalization of `source`, `done` ([[Normalization]]). */
  final case class Normalized(source: ProgrammingState, done: Normalization) extends Outcome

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
      if state.associatedLanguages == Set(Python) then Vector.empty
      else analysis.targets.get(Python) match {
        case Some(Consequence.Changes(found)) => found
        case Some(_) => Vector.empty
        case None => analysis.reading
      }

    /** The code `change` changes as the analysed answer has it: its first line, trimmed and shortened to
      * [[quotedLength]] characters; `None` where it is not located in a module of the answer.
      */
    def code(change: ConversionChange): Option[String] =
      change.location.flatMap(at => at.module.fold(onlyModule)(analysedModule)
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

    /** The only module of a Java or Python answer. */
    private def onlyModule: Option[TextBasedProgramModule] = state match {
      case ProgrammingStateTextBased(Vector(only), _) => Some(only)
      case _ => None
    }
  }

  /** The most characters of code a listed change quotes ([[Analysed.code]]). */
  val quotedLength: Int = 40
}
