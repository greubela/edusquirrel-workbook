package it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.{children, *}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{Collapsible, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.DomElementCollection
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.{ContentFrame, DerivedContentView}

/** Titled card. A `collapsible` card starts expanded; its headline ([[Collapsible.header]]) toggles the content and,
  * while collapsed, shows the start of the content's text in one line. The
  * `icon` marks the card where it becomes a tab, as the editor side panel's previews do. A card has no enlarge button of
  * its own: content that can be shown large lies in a [[ContentFrame]] (see [[ElementCard.preview]]).
  */
case class ElementCard(fullInfo: FullInfo, headline: WorkbookContent, content: DomElementCollection, collapsible: Boolean = false,
    icon: Option[UiIcon] = None) extends HtmlAppElement {

  private lazy val section: Option[Collapsible] = Option.when(collapsible)(Collapsible())

  private def headlineText: Modifier[HtmlElement] = text <-- fullInfo.signals.textSignal(headline)

  /** The content's text as of collapsing, read from the rendered content. */
  private def collapsedPreview(collapsible: Collapsible): HtmlElement = span(cls := "element-card-label__preview",
    child.text <-- collapsible.expanded.map(open => if open then "" else contentElement.ref.textContent.trim.replaceAll("\\s+", " ")))

  lazy val labelElement: Element = h3(cls := "element-card-label",
    section.fold[Modifier[HtmlElement]](headlineText)(collapsible => collapsible.header(span(headlineText), collapsedPreview(collapsible))))

  private def body: Seq[Modifier[HtmlElement]] = Seq(cls := "element-card-content", children <-- content.allElementsSignal)

  /** The content without the headline, as a tab shows it. */
  def contentWithoutLabel: Element = div(body *)

  lazy val contentElement: Element = section.fold(div(body *))(_.body(body *))

  lazy val domElement: Element = div(cls := "element-card", labelElement, contentElement)

  override def getDomElement(): L.Element = domElement
}

object ElementCard {
  /** A card showing `content` as a preview: in a [[ContentFrame]] named after the card, so it can be shown large. */
  def preview(fullInfo: FullInfo, headline: WorkbookContent, content: DomElementCollection, icon: Option[UiIcon] = None): ElementCard =
    ElementCard(fullInfo, headline, ContentFrame(fullInfo, fullInfo.signals.textSignal(headline), content), icon = icon)

  /** A card showing `content` from `sources` as a preview under its label. */
  def derived(sources: DerivedContentView.Sources, content: DerivedContent): ElementCard = {
    val fullInfo = sources.fullInfo
    preview(fullInfo, content.label, DerivedContentView(sources, content.view, fullInfo.signals.textSignal(content.label)),
      DerivedContentView.icon(content.view))
  }
}
