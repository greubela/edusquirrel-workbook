package it.evadid.homepage.workbook.htmlRenderer.controlElements

import com.raquo.laminar.api.L.*
import org.scalajs.dom

/** A menu in the workbook's rails: a rail button showing the current choice and, beside it, a flyout with the choices.
  * The flyout opens while the pointer is over the button or the flyout, and on click or tap; it closes when the
  * pointer leaves, on Escape (focus returns to the button), when focus moves elsewhere and after a choice, which
  * `flyout` signals through the function it is given. The workbook editor's rail uses it as well (`WorkbookEditorPage`).
  */
object RailMenu {

  /** Focus leaving an element or its descendants; it bubbles, unlike blur. */
  private val focusOut = eventProp[dom.FocusEvent]("focusout")

  /** Whether the pointer can hover: there a click only opens the menu the pointer already opened. */
  private def canHover: Boolean = dom.window.matchMedia("(hover: hover)").matches

  def apply(name: Signal[String], kind: String, face: Modifier[Button]*)(flyout: (() => Unit) => Modifier[HtmlElement]): Div = {
    val open = Var(false)
    val close = () => open.set(false)
    val faceButton = button(
      typ := "button", cls := "workbook-jump-rail__button workbook-rail-menu__face",
      aria.label <-- name, title <-- name,
      aria.hasPopup := true, aria.expanded <-- open.signal,
      onClick --> (_ => if canHover then open.set(true) else open.update(!_)),
      face
    )
    div(
      cls := s"workbook-rail-menu workbook-rail-menu--$kind",
      cls("workbook-rail-menu--open") <-- open.signal,
      onMouseEnter --> (_ => open.set(true)),
      onMouseLeave --> (_ => close()),
      onKeyDown.filter(event => event.key == "Escape" && open.now()) --> { _ =>
        close()
        faceButton.ref.focus()
      },
      inContext(menu => focusOut --> { event =>
        // The element receiving focus, null when focus leaves the page.
        val next = event.relatedTarget.asInstanceOf[dom.Node]
        if next == null || !menu.ref.contains(next) then close()
      }),
      faceButton,
      div(cls := "workbook-rail-menu__flyout", hidden <-- open.signal.map(!_), flyout(close))
    )
  }
}
