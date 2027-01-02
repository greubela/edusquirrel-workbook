package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.Try

/** A button that acts and shows the outcome on itself for a while, so no note or dialog pops up: done (a check,
  * [[UiIcon.Copied]], for [[confirmationMillis]]), failed (a warning sign, as long), or asking for a second click
  * (a warning sign in the accent colour, for [[askingMillis]]; the second click runs what was asked). Each outcome names
  * itself in the tooltip. Then the button shows its `icon` and `ready` tooltip again. Every copy and paste confirms
  * itself this way ([[copying]]).
  */
object ConfirmingButton {
  /** What the button shows after acting. */
  enum Outcome {
    case Done(label: Signal[String])
    case Failed(label: Signal[String])
    case Asking(label: Signal[String], confirmed: () => Outcome)
  }

  /** How long a done or failed outcome stays. */
  val confirmationMillis = 2000

  /** How long a question waits for the second click. */
  val askingMillis = 4000

  /** What a copy button says before copying, after copying and when copying failed. */
  final case class Labels(copy: Signal[String], copied: Signal[String], failed: Signal[String])

  /** Copies `text` to the clipboard. */
  def copying(icon: UiIcon, text: () => String, labels: Labels, modifiers: Modifier[Button]*): Button =
    apply(icon, labels.copy, () => Try(dom.window.navigator.clipboard.writeText(text()).toFuture).fold(Future.failed, identity)
      .map(_ => Outcome.Done(labels.copied)).recover(_ => Outcome.Failed(labels.failed)), modifiers *)

  def apply(icon: UiIcon, ready: Signal[String], act: () => Future[Outcome], modifiers: Modifier[Button]*): Button = {
    val shown = Var(Option.empty[Outcome])
    val tooltip = shown.signal.flatMapSwitch(_.fold(ready) {
      case Outcome.Done(label) => label
      case Outcome.Failed(label) => label
      case Outcome.Asking(label, _) => label
    })
    button(typ := "button", cls := "confirming-button",
      cls("confirming-button--done") <-- shown.signal.map(_.exists(_.isInstanceOf[Outcome.Done])),
      cls("confirming-button--failed") <-- shown.signal.map(_.exists(_.isInstanceOf[Outcome.Failed])),
      cls("confirming-button--asking") <-- shown.signal.map(_.exists(_.isInstanceOf[Outcome.Asking])),
      title <-- tooltip, aria.label <-- tooltip,
      child <-- shown.signal.map(_.fold(icon) {
        case Outcome.Done(_) => UiIcon.Copied
        case Outcome.Failed(_) => UiIcon.Error
        case Outcome.Asking(_, _) => UiIcon.Warning
      }).distinct.map(_.element),
      onClick --> (_ => shown.now() match {
        case Some(Outcome.Asking(_, confirmed)) => shown.set(Some(confirmed()))
        case _ => act().foreach(outcome => shown.set(Some(outcome)))
      }),
      shown.signal.changes.flatMapSwitch {
        case None => EventStream.empty
        case Some(Outcome.Asking(_, _)) => EventStream.delay(askingMillis)
        case Some(_) => EventStream.delay(confirmationMillis)
      } --> (_ => shown.set(None)),
      modifiers)
  }
}
