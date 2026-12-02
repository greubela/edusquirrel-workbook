package it.evadid.homepage.webElements.editor.code.EvaEditor

import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.state.StateHelper.RichObservableValue
import it.evadid.core.datastructures.storage.{AsyncDataCache, SyncCacheFunction}
import it.evadid.util.logging.derived.ConsoleLogger
import it.evadid.vm.conversion.ConversionResult
import it.evadid.vm.editing.commits.CommitSize
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}

import scala.concurrent.{ExecutionContext, Future}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.Try

/** Language switching of one Eva editor, independent of its DOM.
  *
  * Conversions run in Futures and are kept per draft and tab by an [[AsyncDataCache]], so hovering or focusing a
  * tab prepares the switch a click then completes. A result is dropped when the draft changed, a newer switch was
  * requested or the editor was unmounted; a successful switch is passed to `commit`.
  */
final class EvaConversionController(draft: Var[ProgrammingState], commit: ProgrammingState => Unit, environment: ProgrammingEnvironment,
    humanLanguage: Signal[HumanLanguage]) {
  import EvaConversionController.*

  /** The page's language, in which converted programs spell the exercise's dictionary names. */
  private val human = Var[HumanLanguage](English)
  private val conversions = AsyncDataCache[(ProgrammingState, EvaEditorTab, HumanLanguage), ConversionResult](ConsoleLogger("EvaConversions"),
    SyncCacheFunction((source, tab, language) => Try(tab.convert(source, environment, language)).fold(error => ConversionResult.failed(source, error), identity)),
    capacity = Some(16))
  /** The languages whose conversion of the current draft was prepared; their tabs show why they are blocked. */
  private val prepared = Var(Set.empty[ProgrammingLanguage])
  private val request = Var(Option.empty[Request])
  private val lastSwitch = Var(Option.empty[ConversionResult])
  private val mounted = Var(false)

  /** The outcome of the last requested switch until the draft changes. */
  val lastOutcome: Signal[Option[ConversionResult]] = lastSwitch.signal

  /** Why and where the last switch failed, for the editor to mark in its source. */
  val marker: Signal[Option[EvaConversionFailure]] = lastSwitch.signal.map(_.flatMap(EvaConversionFailure.of))

  def error: Option[EvaConversionFailure] = lastSwitch.now().flatMap(EvaConversionFailure.of)

  /** Why switching to `tab` fails for the current draft, once its prepared conversion has completed. */
  def blockedBy(tab: EvaEditorTab): Signal[Option[EvaConversionFailure]] =
    draft.signal.combineWith(prepared.signal.map(_.contains(tab.language)).distinct).flatMapSwitch {
      case (source, true) => conversions.loadIntoVariable((converted(source), tab, human.now())).observeLoadedValues.toOptionSignal()
        .map(_.flatMap(EvaConversionFailure.of))
      case _ => Val(None)
    }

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
      request.set(Some(token))
      check(tab, source).map { outcome =>
        if mounted.now() && request.now().contains(token) && draft.now() == shown then {
          outcome.finalState.foreach { converted =>
            lastSwitch.set(None)
            request.set(None)
            commit(converted)
          }
          lastSwitch.set(Some(outcome))
        }
      }
    }

  /** The (shared) conversion of the current draft to `tab`'s language. */
  def check(tab: EvaEditorTab, source: ProgrammingState = converted(draft.now())): Future[ConversionResult] =
    if source.associatedLanguage == tab.language then Future.successful(ConversionResult(source, Some(source), Seq.empty))
    else {
      if source == converted(draft.now()) then prepared.update(_ + tab.language)
      conversions.loadAsFuture((source, tab, human.now()))
    }

  /** What a switch converts: the draft with its uncommitted changes up to unreadable statements committed. */
  private def converted(shown: ProgrammingState): ProgrammingState = ProgrammingState.committed(shown, CommitSize.Unreadable)

  private def forget(): Unit = Var.set(request -> None, lastSwitch -> None, prepared -> Set.empty)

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
}
