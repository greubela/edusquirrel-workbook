package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.workbook.htmlRenderer.DomElementCollection
import it.evadid.workbook.abstractions.InteractionEditorLabel
import org.scalajs.dom

import scala.scalajs.js

/** The one way to show content large (see docs/lookandfeel/content-frame.md): every shown content except running text (a drawing, a
  * program, a comparison, a console, code, an image) lies in a frame, wherever it is embedded (an overview card, the
  * editor's side panel, a matching or sorting item, a choice option). The frame brings the enlarge button; cards, lines,
  * tabs and interactions have none of their own.
  *
  * Enlarged, the frame itself is lifted above the page (a popover in the top layer) under a header with its name and a
  * close button: nothing is created twice, boards keep their zoom and step, and they follow the frame's size. Escape, the
  * × or a click beside it returns it. A frame inside an enlarged frame shows no button, so enlarging never nests.
  */
object ContentFrame {
  private val onToggle = new EventProp[dom.Event]("toggle")

  /** Events an enlarged frame keeps from its surroundings: inside an item that is itself a button (a matching item), a
    * click or drag in the enlarged content must not select or move the item.
    */
  private val contained = Seq(onClick, onDblClick, new EventProp[dom.PointerEvent]("pointerdown"),
    new EventProp[dom.PointerEvent]("pointerup"), new EventProp[dom.MouseEvent]("mousedown"))

  /** A frame and its enlarge button, apart: an item that is itself a button places the button beside it, since a
    * button inside a button is not allowed. The button shows while `enlargeable` (e.g. only for a program its preview
    * cuts off).
    */
  final case class Parts(frame: Element, button: Element)

  /** The row of buttons in a frame's corner: its enlarge button and the controls its content lends it, such as a
    * board's reset button (TurtleJsxGraphRenderer), so they stand side by side however the content lies in the frame.
    */
  val ControlsClass = "content-frame__controls"

  /** `content` in a frame named `name`, with its enlarge button in the frame's corner. */
  def apply(fullInfo: FullInfo, name: Signal[String], content: DomElementCollection,
      enlargeable: Signal[Boolean] = Val(true)): Element = {
    val parts = build(fullInfo, name, content, enlargeable)
    parts.frame.amend(div(cls := ControlsClass, parts.button))
  }

  /** As [[apply]], with the button returned apart for the caller to place. */
  def detached(fullInfo: FullInfo, name: Signal[String], content: DomElementCollection,
      enlargeable: Signal[Boolean] = Val(true)): Parts = build(fullInfo, name, content, enlargeable)

  private def build(fullInfo: FullInfo, name: Signal[String], content: DomElementCollection, enlargeable: Signal[Boolean]): Parts = {
    val closeText = fullInfo.signals.textSignal(InteractionEditorLabel.Editor("CloseEnlarged"))
    val enlargeText = fullInfo.signals.textSignal(InteractionEditorLabel.Editor("Enlarge"))

    // The popover attribute exists only while the frame is enlarged.
    def isOpen(frame: dom.Element): Boolean = frame.hasAttribute("popover")

    lazy val frame: Element = div(cls := "content-frame",
      // The popover attribute exists only while enlarged: a popover's default styles would hide the closed frame.
      onToggle --> { event =>
        if event.asInstanceOf[js.Dynamic].newState.asInstanceOf[String] == "closed" then frame.ref.removeAttribute("popover")
      },
      contained.map(event => event --> { (e: dom.Event) => if isOpen(frame.ref) then e.stopPropagation() }),
      div(cls := "content-frame__header",
        span(cls := "content-frame__title", text <-- name),
        button(typ := "button", cls := "content-frame__close", aria.label <-- closeText, title <-- closeText, "×",
          onClick --> (_ => frame.ref.asInstanceOf[js.Dynamic].hidePopover()))),
      div(cls := "content-frame__content", children <-- content.allElementsSignal))

    val enlarge = button(typ := "button", cls := "content-frame__enlarge", aria.label <-- enlargeText, title <-- enlargeText,
      UiIcon.Zoom.element, display <-- enlargeable.map(if _ then "" else "none"),
      onClick --> { event =>
        // A click on the button must not reach an item around it.
        event.stopPropagation()
        frame.ref.setAttribute("popover", "auto")
        frame.ref.asInstanceOf[js.Dynamic].showPopover()
      })
    Parts(frame, enlarge)
  }
}
