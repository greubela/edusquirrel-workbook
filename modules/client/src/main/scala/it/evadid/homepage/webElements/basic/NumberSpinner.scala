package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.number.NumberMode
import it.evadid.facades.Algebrite
import scala.scalajs.concurrent.JSExecutionContext

/** A number field with buttons beside it that step its number up and down by its mode's step
  * ([[NumberMode.stepped]]): number answers and the simulators' number fields use it. The buttons wait for Algebrite,
  * which calculates the step, to load.
  */
object NumberSpinner {
  private lazy val algebriteReady: Signal[Boolean] = Signal.fromFuture(Algebrite.preload())(using JSExecutionContext.queue).map(_.nonEmpty)

  /** `field` with the step buttons; a step sets `set` to the stepped `text`. */
  def apply(field: HtmlElement, mode: NumberMode, text: () => String, set: String => Unit): HtmlElement = {
    def step(up: Boolean): Unit = set(mode.stepped(text(), up, expression => Algebrite.loaded.run(expression)))
    span(cls := "number-spinner", field,
      span(cls := "number-spinner__buttons",
        button(typ := "button", cls := "number-spinner__button", aria.label := "Increase number", UiIcon.Chevron.element, disabled <-- algebriteReady.map(!_),
          onClick --> (_ => step(true))),
        button(typ := "button", cls := "number-spinner__button", aria.label := "Decrease number", UiIcon.Chevron.element, disabled <-- algebriteReady.map(!_),
          onClick --> (_ => step(false)))))
  }
}
