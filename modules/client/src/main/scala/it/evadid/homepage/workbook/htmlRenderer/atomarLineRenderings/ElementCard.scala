package it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.{children, *}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.Collapsible
import it.evadid.homepage.workbook.htmlRenderer.DomElementCollection

/** Titled card. A `collapsible` card starts expanded; its headline ([[Collapsible.header]]) toggles the content. */
case class ElementCard(fullInfo: FullInfo, headline: LanguageMapContentId, content: DomElementCollection, collapsible: Boolean = false) extends HtmlAppElement {

  private lazy val section: Option[Collapsible] = Option.when(collapsible)(Collapsible())

  private def headlineText: Modifier[HtmlElement] = text <-- laminarHelper(fullInfo).plaintextStringSignal(headline)

  lazy val labelElement: Element = h3(cls := "element-card-label",
    section.fold[Modifier[HtmlElement]](headlineText)(_.header(span(headlineText))))

  lazy val contentElement: Element = {
    val body: Seq[Modifier[HtmlElement]] = Seq(cls := "element-card-content", children <-- content.allElementsSignal)
    section.fold(div(body*))(_.body(body*))
  }

  lazy val domElement: Element = div(cls := "element-card", labelElement, contentElement)

  override def getDomElement(): L.Element = domElement
}
