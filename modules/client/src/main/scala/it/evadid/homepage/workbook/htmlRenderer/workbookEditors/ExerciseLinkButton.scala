package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.workbook.abstractions.{InteractionEditorLabel, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.content.SingleExercise
import org.scalajs.dom
import org.scalajs.dom.URL

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.Try

/** Copies the link that opens `exercise` on its own on the Eva page (`homepage/evaEditor`, [[SingleExercise]]), where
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
      .map(_.flatMap(info => SingleExercise.addressOf(info.loadedWorkbook.workbookId, exercise))).distinct
      .map(_.map(address => element(fullInfo, address)))

  /** The Eva page's address for `address` ([[SingleExercise.Address.path]]), resolved against the workbook page, which
    * lies directly in `homepage/`.
    */
  private def link(address: SingleExercise.Address): String =
    new URL("../" + address.path, dom.window.location.href).href

  private def element(fullInfo: FullInfo, address: SingleExercise.Address): Element = {
    def label(key: String): Signal[String] = fullInfo.signals.textSignal(InteractionEditorLabel.ProgrammingEditor(key))

    val note = Var(Note.Closed)
    val target = link(address)

    def copy(): Unit =
      Try(dom.window.navigator.clipboard.writeText(target).toFuture).fold(Left(_), Right(_)).fold(
        _ => note.set(Note.ToCopy),
        _.onComplete(result => note.set(if result.isSuccess then Note.Copied else Note.ToCopy)))

    span(cls := "exercise-link",
      button(typ := "button", title <-- label("LinkToCopy"), UiIcon.Link.element, span(child.text <-- label("CopyLink")),
        onClick --> (_ => copy())),
      child.maybe <-- note.signal.map {
        case Note.Closed => None
        case shown => Some(div(cls := "exercise-link__note", role := "status",
          div(cls := "exercise-link__head",
            span(child.text <-- label(if shown == Note.Copied then "LinkCopied" else "LinkToCopy")),
            button(typ := "button", cls := "exercise-link__close", aria.label <-- label("LinkClose"),
              UiIcon.Close.element, onClick --> (_ => note.set(Note.Closed)))),
          input(cls := "exercise-link__url", readOnly := true, value := target, onFocus --> (event => event.target.asInstanceOf[dom.html.Input].select())),
          p(cls := "exercise-link__explanation", child.text <-- label("LinkExplanation"))))
      },
      note.signal.changes.filter(_ == Note.Copied).flatMapSwitch(_ => EventStream.delay(confirmationMillis)) --> (_ => note.set(Note.Closed)))
  }
}
