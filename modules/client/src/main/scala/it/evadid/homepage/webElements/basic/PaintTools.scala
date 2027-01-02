package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*

/** The tools to paint or draw with, colours and an eraser, of which one is in hand. */
object PaintTools {
  /** `tools` side by side, named by `name` for screen readers. */
  def apply(name: Signal[String], tools: Modifier[HtmlElement]*): HtmlElement = div(cls := "paint-tools", role := "group", aria.label <-- name, tools)

  /** A tool called `name`, with its colour, set by `swatch`, before it; without one the eraser. */
  def tool(name: Signal[String], swatch: Option[Modifier[HtmlElement]], inHand: Signal[Boolean], take: () => Unit): HtmlElement =
    button(typ := "button", cls := "paint-tools__tool", aria.pressed <-- inHand.map(_.toString),
      swatch.map(color => span(cls := "color-swatch", color)), span(child.text <-- name), onClick --> (_ => take()))
}
