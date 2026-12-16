package it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.{children, *}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{Collapsible, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.DomElementCollection

/** Titled card. A `collapsible` card starts expanded; its headline ([[Collapsible.header]]) toggles the content. The
  * `icon` marks the card where it becomes a tab, as the editor side panel's previews do.
  */
case class ElementCard(fullInfo: FullInfo, headline: LanguageMapContentId, content: DomElementCollection, collapsible: Boolean = false,
    icon: Option[UiIcon] = None) extends HtmlAppElement {

  private lazy val section: Option[Collapsible] = Option.when(collapsible)(Collapsible())

  private def headlineText: Modifier[HtmlElement] = text <-- fullInfo.signals.textSignal(headline)

  lazy val labelElement: Element = h3(cls := "element-card-label",
    section.fold[Modifier[HtmlElement]](headlineText)(_.header(span(headlineText))))

  lazy val contentElement: Element = {
    val body: Seq[Modifier[HtmlElement]] = Seq(cls := "element-card-content", children <-- content.allElementsSignal)
    section.fold(div(body *))(_.body(body *))
  }

  lazy val domElement: Element = div(cls := "element-card", labelElement, contentElement)

  override def getDomElement(): L.Element = domElement
}
