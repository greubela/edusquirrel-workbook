package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*

/** A number field with buttons beside it that step its number up and down: number tasks and the simulators' number
  * fields use it.
  */
object NumberSpinner {

  /** `field` with the step buttons; `stepped(up)` steps the number one step up (`true`) or down. */
  def apply(field: HtmlElement, stepped: Boolean => Unit): HtmlElement =
    span(cls := "number-spinner", field,
      span(cls := "number-spinner__buttons",
        button(typ := "button", cls := "number-spinner__button", aria.label := "Increase number", "▲", onClick --> (_ => stepped(true))),
        button(typ := "button", cls := "number-spinner__button", aria.label := "Decrease number", "▼", onClick --> (_ => stepped(false)))))
}
