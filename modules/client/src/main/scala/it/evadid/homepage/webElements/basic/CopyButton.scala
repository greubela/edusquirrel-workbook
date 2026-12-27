package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import org.scalajs.dom

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.Try

/** A button that copies `text` to the clipboard and confirms it on itself: for [[confirmationMillis]] its icon becomes
  * a check ([[UiIcon.Copied]]) and its tooltip says `labels.copied`; where the browser refuses to copy, a warning sign
  * with `labels.failed` instead. Then it shows `icon` and `labels.copy` again. The one confirmation of every copy (the
  * link to an exercise, an answer), so no note or dialog pops up.
  */
object CopyButton {
  /** What the button says before copying, after copying and when copying failed. */
  final case class Labels(copy: Signal[String], copied: Signal[String], failed: Signal[String])

  private enum Shown {
    case Ready, Copied, Failed
  }

  /** How long the confirmation stays. */
  val confirmationMillis = 2000

  def apply(icon: UiIcon, text: () => String, labels: Labels, modifiers: Modifier[Button]*): Button = {
    val shown = Var(Shown.Ready)

    def copy(): Unit =
      Try(dom.window.navigator.clipboard.writeText(text()).toFuture).fold(
        _ => shown.set(Shown.Failed),
        _.onComplete(result => shown.set(if result.isSuccess then Shown.Copied else Shown.Failed)))

    val tooltip = shown.signal.flatMapSwitch {
      case Shown.Ready => labels.copy
      case Shown.Copied => labels.copied
      case Shown.Failed => labels.failed
    }
    button(typ := "button", cls := "copy-button", cls("copy-button--copied") <-- shown.signal.map(_ == Shown.Copied),
      cls("copy-button--failed") <-- shown.signal.map(_ == Shown.Failed), title <-- tooltip, aria.label <-- tooltip,
      child <-- shown.signal.map {
        case Shown.Ready => icon.element
        case Shown.Copied => UiIcon.Copied.element
        case Shown.Failed => UiIcon.Warning.element
      },
      onClick --> (_ => copy()),
      shown.signal.changes.filter(_ != Shown.Ready).flatMapSwitch(_ => EventStream.delay(confirmationMillis)) --> (_ => shown.set(Shown.Ready)),
      modifiers)
  }
}
