package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.number.NumberMode

/** A number field with buttons beside it that step its number up and down by its mode's step
  * ([[NumberMode.stepped]]): number answers and the simulators' number fields use it.
  */
object NumberSpinner {
  /** `field` with the step buttons; a step sets `set` to the stepped `text`. */
  def apply(field: HtmlElement, mode: NumberMode, text: () => String, set: String => Unit): HtmlElement = {
    def step(up: Boolean): Unit = set(mode.stepped(text(), up))
    span(cls := "number-spinner", field,
      span(cls := "number-spinner__buttons",
        button(typ := "button", cls := "number-spinner__button", aria.label := "Increase number", UiIcon.Chevron.element,
          onClick --> (_ => step(true))),
        button(typ := "button", cls := "number-spinner__button", aria.label := "Decrease number", UiIcon.Chevron.element,
          onClick --> (_ => step(false)))))
  }
}
