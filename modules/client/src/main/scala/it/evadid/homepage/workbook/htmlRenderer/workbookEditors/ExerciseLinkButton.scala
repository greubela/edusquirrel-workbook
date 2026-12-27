package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.control.startup.SitePages
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.time.LocalZone

import it.evadid.workbook.abstractions.{InteractionEditorLabel, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.content.SingleExercise
import org.scalajs.dom

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.Try

/** Copies the link that opens `exercise` on its own on the Eva page (`homepage/editor/eva`, [[SingleExercise]]), where
  * the open workbook offers one, so that teachers can hand out a single exercise. A note below the button confirms the
  * copy with the link and what it opens and closes after a few seconds; where the browser refuses to copy, it shows the
  * link to copy by hand until closed.
  */
object ExerciseLinkButton {
  private enum Note {
    case Closed, Copied, ToCopy
  }

  /** How long the confirmation stays. */
  private val confirmationMillis = 5000

  def apply(fullInfo: FullInfo, exercise: WorkbookInteractionElement[? <: InteractionFormat]): Modifier[HtmlElement] =
    child.maybe <-- fullInfo.signals.workbook
      .map(_.flatMap(info => SingleExercise.addressOf(info.loadedWorkbook.workbookId, exercise, LocalZone.today()))).distinct
      .map(_.map(address => element(fullInfo, address)))

  /** The Eva page's full address for `address` ([[SingleExercise.Address.href]]). */
  private def link(address: SingleExercise.Address): String = SitePages.url(address.href)

  private def element(fullInfo: FullInfo, address: SingleExercise.Address): Element = {
    def label(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

    val note = Var(Note.Closed)
    val target = link(address)

    def copy(): Unit =
      Try(dom.window.navigator.clipboard.writeText(target).toFuture).fold(Left(_), Right(_)).fold(
        _ => note.set(Note.ToCopy),
        _.onComplete(result => note.set(if result.isSuccess then Note.Copied else Note.ToCopy)))

    span(cls := "exercise-link",
      button(typ := "button", title <-- label(InteractionEditorLabel.ProgrammingEditor("LinkToCopy")), UiIcon.Link.element, span(child.text <-- label(InteractionEditorLabel.ProgrammingEditor("CopyLink"))),
        onClick --> (_ => copy())),
      child.maybe <-- note.signal.map {
        case Note.Closed => None
        case shown => Some(div(cls := "exercise-link__note", role := "status",
          div(cls := "exercise-link__head",
            span(child.text <-- label(if shown == Note.Copied then InteractionEditorLabel.ProgrammingEditor("LinkCopied") else InteractionEditorLabel.ProgrammingEditor("LinkToCopy"))),
            button(typ := "button", cls := "exercise-link__close", aria.label <-- label(InteractionEditorLabel.ProgrammingEditor("LinkClose")),
              UiIcon.Close.element, onClick --> (_ => note.set(Note.Closed)))),
          input(cls := "exercise-link__url", readOnly := true, value := target, onFocus --> (event => event.target.asInstanceOf[dom.html.Input].select())),
          p(cls := "exercise-link__explanation", child.text <-- label(InteractionEditorLabel.ProgrammingEditor("LinkExplanation")))))
      },
      note.signal.changes.filter(_ == Note.Copied).flatMapSwitch(_ => EventStream.delay(confirmationMillis)) --> (_ => note.set(Note.Closed)))
  }
}
