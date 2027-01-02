package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
import org.scalajs.dom

import scala.scalajs.js

/** A box that shows what a control explains or summarizes while the control is hovered or focused: below it (`Below`;
  * above it where the control stands in the window's lower half, so the box has room), above its right end (`Above`) or beside its right edge (`Beside`). The box is a popover in the top layer, placed in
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

  /** The control's corner the box starts at, in viewport coordinates; `upwards` from there where a box below has no room. */
  private final case class Corner(x: Double, y: Double, upwards: Boolean = false)

  /** Modifiers for the control: `box` shows while it is hovered or focused and `shown` holds. */
  def apply(id: String, box: HtmlElement, shown: Signal[Boolean] = Val(true), placement: Placement = Placement.Below): Seq[Modifier[HtmlElement]] = {
    val control = Var(Option.empty[dom.Element])

    def over(target: dom.EventTarget): Unit = control.set(Some(target.asInstanceOf[dom.Element]))

    Seq(
      aria.describedBy := id,
      onMouseEnter --> (event => over(event.currentTarget)),
      onFocus --> (event => over(event.currentTarget)),
      onMouseLeave.mapTo(None) --> control,
      onBlur.mapTo(None) --> control,
      at(control.signal.combineWith(shown).map((element, explained) => element.filter(_ => explained)), box.amend(idAttr := id), placement))
  }

  /** `box`, shown at `control` while there is one: for controls that are no Laminar elements, such as the signs in a code
    * editor's gutter, which their host watches and which name themselves.
    */
  def at(control: Signal[Option[dom.Element]], box: HtmlElement, placement: Placement): HtmlElement = {
    val corner = control.map(_.map { element =>
      val rect = element.getBoundingClientRect()
      placement match {
        case Placement.Below if rect.bottom > dom.window.innerHeight / 2 => Corner(rect.left, rect.top, upwards = true)
        case Placement.Below => Corner(rect.left, rect.bottom)
        case Placement.Above | Placement.Beside => Corner(rect.right, rect.top)
      }
    })
    box.amend(cls := s"hover-box ${placement.css}", htmlAttr("popover", StringAsIsCodec) := "manual",
      left <-- corner.map(_.fold("")(at => s"${at.x}px")),
      top <-- corner.map(_.fold("")(at => s"${at.y}px")),
      cls("hover-box--upwards") <-- corner.map(_.exists(_.upwards)),
      inContext(element => control.map(_.nonEmpty).distinct --> (show(element.ref, _))))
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
