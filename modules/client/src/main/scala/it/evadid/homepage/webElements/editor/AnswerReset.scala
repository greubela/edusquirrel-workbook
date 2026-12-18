package it.evadid.homepage.webElements.editor

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.control.InteractionSignals.*

/** An editor's Reset: back to where the exercise starts, and whether the answer already is there (`unavailable`).
  * A whole answer resets through its history ([[of]]), as Eva's history buttons do; a part of an answer that a
  * nested editor holds resets as an ordinary change ([[toValue]]). See `docs/editor-building-blocks.md`.
  */
final case class AnswerReset(unavailable: Signal[Boolean], reset: () => Unit) {
  /** The Reset button: disabled while `locked` or where there is nothing to reset. `before` stops what the editor runs
    * on the answer (mining, playback) and `after` brings along what does not yet follow the answer by itself.
    */
  def button(label: Signal[String], locked: Signal[Boolean], before: () => Unit = () => (), after: () => Unit = () => ()): Element =
    L.button(typ := "button", text <-- label,
      disabled <-- locked.combineWith(unavailable).map(_ || _).distinct,
      onClick --> (_ => {
        before()
        reset()
        after()
      }))
}

object AnswerReset {
  /** `interaction`'s answer back to its exercise's default, recorded in its history as a reset
    * ([[it.evadid.workbook.history.AnswerNavigation.reset]]): «latest» returns to the answer written before it.
    */
  def of[F <: InteractionFormat](interactions: InteractionController, interaction: WorkbookInteractionElement[F]): AnswerReset =
    AnswerReset(interactions.navigationSignal(interaction).map(_.reset.isEmpty).distinct,
      () => interactions.navigate(interaction, _.reset))

  /** `answer` set to `start` as an ordinary change: a part of a larger answer, not a return in its history. */
  def toValue[A](answer: Var[A], start: A): AnswerReset =
    AnswerReset(answer.signal.map(_ == start).distinct, () => answer.set(start))
}
