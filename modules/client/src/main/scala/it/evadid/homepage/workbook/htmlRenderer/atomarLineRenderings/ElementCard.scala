package it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.{children, *}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{Collapsible, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.DomElementCollection
import it.evadid.workbook.abstractions.InteractionEditorLabel
import org.scalajs.dom

import scala.scalajs.js

/** Titled card. A `collapsible` card starts expanded; its headline ([[Collapsible.header]]) toggles the content. The
  * `icon` marks the card where it becomes a tab, as the editor side panel's previews do. An `enlargeable` card shows its
  * content large on request ([[ElementCard.enlargeable]]): the button sits beside the headline, or, where the content is
  * shown without it (a tab), in the content's corner. Collapsible cards hold text (task, hints, checks) and never enlarge.
  */
case class ElementCard(fullInfo: FullInfo, headline: LanguageMapContentId, content: DomElementCollection, collapsible: Boolean = false,
    icon: Option[UiIcon] = None, enlargeable: Boolean = true) extends HtmlAppElement {

  private lazy val section: Option[Collapsible] = Option.when(collapsible)(Collapsible())

  private def enlarges: Boolean = enlargeable && !collapsible

  private def headlineText: Modifier[HtmlElement] = text <-- fullInfo.signals.textSignal(headline)

  lazy val labelElement: Element = h3(cls := "element-card-label",
    section.fold[Modifier[HtmlElement]](headlineText)(_.header(span(headlineText))),
    Option.when(enlarges)(ElementCard.enlargeButton(fullInfo, contentElement.ref)))

  private def body(withButton: Boolean): Seq[Modifier[HtmlElement]] =
    Seq(cls := "element-card-content") ++ Option.when(enlarges)(ElementCard.enlargeable(fullInfo, headline, withButton)) :+
      (children <-- content.allElementsSignal)

  /** The content without the headline, as a tab shows it; the enlarge button then sits in its corner. */
  def contentWithoutLabel: Element = div(body(withButton = true) *)

  lazy val contentElement: Element = section.fold(div(body(withButton = false) *))(_.body(body(withButton = false) *))

  lazy val domElement: Element = div(cls := "element-card", labelElement, contentElement)

  override def getDomElement(): L.Element = domElement
}

object ElementCard {
  private val onToggle = new EventProp[dom.Event]("toggle")

  /** Makes the element it is added to enlargeable: the element itself is lifted above the page (a popover in the top
    * layer), under a header with `headline` and a close button, `withButton` beside a button in its corner that does so.
    * Nothing is created twice and nothing is rebuilt: the same element, with its boards and state, is shown large and
    * returns to its place on closing (close button, Escape or a click beside it). Boards follow their container's size.
    */
  def enlargeable(fullInfo: FullInfo, headline: LanguageMapContentId, withButton: Boolean): Modifier[HtmlElement] = {
    val closeText = fullInfo.signals.textSignal(InteractionEditorLabel.Editor("CloseEnlarged"))
    inContext { (card: HtmlElement) =>
      Seq[Modifier[HtmlElement]](
        cls := "element-card-content--enlargeable",
        // The popover attribute exists only while enlarged: a popover's default styles would hide the closed card.
        onToggle --> { event =>
          if event.asInstanceOf[js.Dynamic].newState.asInstanceOf[String] == "closed" then card.ref.removeAttribute("popover")
        },
        div(cls := "element-card-enlarged__header",
          span(cls := "element-card-enlarged__title", text <-- fullInfo.signals.textSignal(headline)),
          button(typ := "button", cls := "element-card-enlarged__close", aria.label <-- closeText, title <-- closeText, "×",
            onClick --> (_ => card.ref.asInstanceOf[js.Dynamic].hidePopover()))),
        Option.when(withButton)(enlargeButton(fullInfo, card.ref, cls := "element-card-enlarge--corner")))
    }
  }

  /** The button showing `target`, an [[enlargeable]] element, large. */
  def enlargeButton(fullInfo: FullInfo, target: => dom.Element, modifiers: Modifier[HtmlElement]*): HtmlElement = {
    val enlargeText = fullInfo.signals.textSignal(InteractionEditorLabel.Editor("Enlarge"))
    button(typ := "button", cls := "element-card-enlarge", aria.label <-- enlargeText, title <-- enlargeText,
      UiIcon.Zoom.element, modifiers, onClick --> { _ =>
        target.setAttribute("popover", "auto")
        target.asInstanceOf[js.Dynamic].showPopover()
      })
  }
}
