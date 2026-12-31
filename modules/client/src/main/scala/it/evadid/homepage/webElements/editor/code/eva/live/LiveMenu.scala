package it.evadid.homepage.webElements.editor.code.eva.live

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.HtmlDropdownMenu
import org.scalajs.dom

/** The live mode's context menu, one at a time: opened by a right click where the pointer is, or by a click or the
  * keyboard beside what was chosen, below it in the window's upper half and above it in the lower, so it never covers
  * what a double click means. A press anywhere else, Escape and choosing an entry close it.
  */
final class LiveMenu {
  private val shown = Var(Option.empty[LiveMenu.Opened])

  def close(): Unit = shown.set(None)

  /** Opens `entries` for `event`; entries close the menu before they act ([[entry]]). */
  def open(event: dom.MouseEvent, entries: Seq[HtmlAppElement]): Unit = {
    val chosen = event.currentTarget.asInstanceOf[dom.Element].getBoundingClientRect()
    val atPointer = event.`type` == "contextmenu" && (event.clientX != 0 || event.clientY != 0)
    val (left, top, bottom) = if atPointer then (event.clientX, event.clientY, event.clientY) else (chosen.left, chosen.top, chosen.bottom)
    val height = dom.window.innerHeight
    shown.set(Some(LiveMenu.Opened(if bottom > height / 2 then s"bottom: ${height - top}px" else s"top: ${bottom}px", left, entries)))
  }

  def entry(label: Signal[String])(act: => Unit): HtmlAppElement = HtmlDropdownMenu.menuItem(label, _ => {
    close()
    act
  })

  val element: Modifier[HtmlElement] = child.maybe <-- shown.signal.map(_.map { menu =>
    div(cls := "dropdown-list live-menu", styleAttr := s"${menu.vertical}; --live-menu-left: ${menu.left}px",
      inContext(node => documentEvents(_.onPointerDown) --> { event =>
        if !node.ref.contains(event.target.asInstanceOf[dom.Node]) then close()
      }),
      onContextMenu.preventDefault --> (_ => ()),
      // Escape closes the menu, not the dialog Eva is shown in.
      documentEvents(_.onKeyDown.useCapture.filter(_.key == "Escape").preventDefault.stopPropagation) --> (_ => close()),
      onMountCallback(context => Option(context.thisNode.ref.querySelector("[role=menuitem]")).foreach(_.asInstanceOf[dom.HTMLElement].focus())),
      HtmlDropdownMenu(Var(true), menu.entries).getDomElement())
  })
}

object LiveMenu {
  /** An open menu: the style placing its upper or lower edge, and its left one. */
  private final case class Opened(vertical: String, left: Double, entries: Seq[HtmlAppElement])
}
