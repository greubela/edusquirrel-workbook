package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
import org.scalajs.dom

import scala.scalajs.js

/** A box that shows what a control explains or summarizes while the control is hovered or focused: below it (`Below`),
  * above its right end (`Above`) or beside its right edge (`Beside`). The box is a popover in the top layer, placed in
  * viewport coordinates, so no scrolling or clipping ancestor (a tab list, an editor's containment, a card) cuts it off.
  * It only shows; it takes no pointer input, so the control's own click acts. The box is the control's accessible
  * description; the control names itself (`aria-label`), as text in the box would otherwise join its name.
  */
object HoverBox {
  enum Placement(val css: String) {
    case Below extends Placement("hover-box--below")
    case Above extends Placement("hover-box--above")
    case Beside extends Placement("hover-box--beside")
  }

  /** Modifiers for the control: `box` shows while it is hovered or focused and `shown` holds. */
  def apply(id: String, box: HtmlElement, shown: Signal[Boolean] = Val(true), placement: Placement = Placement.Below): Seq[Modifier[HtmlElement]] = {
    val at = Var(Option.empty[(Double, Double)])

    def place(target: dom.EventTarget): Unit = {
      val rect = target.asInstanceOf[dom.Element].getBoundingClientRect()
      at.set(Some(placement match {
        case Placement.Below => rect.left -> rect.bottom
        case Placement.Above => rect.right -> rect.top
        case Placement.Beside => rect.right -> rect.top
      }))
    }

    Seq(
      aria.describedBy := id,
      onMouseEnter --> (event => place(event.currentTarget)),
      onFocus --> (event => place(event.currentTarget)),
      onMouseLeave.mapTo(None) --> at,
      onBlur.mapTo(None) --> at,
      box.amend(idAttr := id, cls := s"hover-box ${placement.css}", htmlAttr("popover", StringAsIsCodec) := "manual",
        left <-- at.signal.map(_.fold("")((x, _) => s"${x}px")),
        top <-- at.signal.map(_.fold("")((_, y) => s"${y}px")),
        inContext(element => at.signal.map(_.nonEmpty).combineWith(shown).map(_ && _).distinct --> (show(element.ref, _)))))
  }

  /** Shows or hides the popover `box` where the browser has popovers; elsewhere it stays a description only. */
  private def show(box: dom.html.Element, shown: Boolean): Unit = {
    val popover = box.asInstanceOf[js.Dynamic]
    if js.typeOf(popover.showPopover) == "function" && box.isConnected then
      try {
        if shown then popover.showPopover() else popover.hidePopover()
      }
      catch {
        case _: js.JavaScriptException => ()
      } // already in the requested state
  }
}
