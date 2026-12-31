package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.number.NumberMode
import it.evadid.facades.Algebrite
import scala.scalajs.concurrent.JSExecutionContext

/** A number field with buttons beside it that step its number up and down by its mode's step
  * ([[NumberMode.stepped]]): number answers and the simulators' number fields use it. Where the mode steps with
  * Algebrite, the buttons wait for it to load.
  */
object NumberSpinner {
  private lazy val algebriteReady: Signal[Boolean] = Signal.fromFuture(Algebrite.preload())(using JSExecutionContext.queue).map(_.nonEmpty)

  /** A field for a whole number from `min` to `max`, typed or stepped by one; out of range it is clamped.
    * The field shows the number accepted, also where it was the current one already.
    */
  def whole(current: Signal[Int], min: Int, max: Int, update: Int => Unit): HtmlElement = {
    val field = input(typ := "text", inputMode := "numeric", value <-- current.map(_.toString))

    def set(text: String): Unit = NumberMode.Integer.read(text).map(_.value.max(min).min(max).toInt).foreach { accepted =>
      field.ref.value = accepted.toString
      update(accepted)
    }

    field.amend(onChange.mapToValue --> set)
    NumberSpinner(field, NumberMode.Integer, () => field.ref.value, set)
  }

  /** `field` with the step buttons; a step sets `set` to the stepped `text`. */
  def apply(field: HtmlElement, mode: NumberMode, text: () => String, set: String => Unit): HtmlElement = {
    val ready = if mode.stepsWithAlgebrite then algebriteReady else Val(true)
    def step(up: Boolean): Unit = set(mode.stepped(text(), up, expression => Algebrite.loaded.run(expression)))
    span(cls := "number-spinner", field,
      span(cls := "number-spinner__buttons",
        button(typ := "button", cls := "number-spinner__button", aria.label := "Increase number", UiIcon.Chevron.element, disabled <-- ready.map(!_),
          onClick --> (_ => step(true))),
        button(typ := "button", cls := "number-spinner__button", aria.label := "Decrease number", UiIcon.Chevron.element, disabled <-- ready.map(!_),
          onClick --> (_ => step(false)))))
  }
}
