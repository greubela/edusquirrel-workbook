package it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.HtmlButtonElement
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.workbook.htmlRenderer.{DomElementCollection, LaminarRenderHelper}
import it.evadid.workbook.abstractions.*

trait AtomarLineRendering extends HtmlAppElement {

  def getDomElement(): Element = render

  lazy val render: Element
  lazy val elementsWithoutContainer: DomElementCollection

  protected val elementCssString: String = "workbook-element"
  protected val displayCssString: String = "display-element"
  protected val interactionCssString: String = "interaction-element"
  protected val interactionContentCssString: String = "interaction-element-content"
  protected val structureCssString: String = "structure-element"

  protected def getCssString(workbookElement: WorkbookElement): String = workbookElement match {
    case d: WorkbookDisplayElement => displayCssString
    case i: WorkbookInteractionElement[? <: InteractionFormat] => interactionCssString
    case s: WorkbookStructureElement[?] => structureCssString
  }
}

object AtomarLineRendering {

  def exerciseContainerTitleLine(fullInfo: FullInfo, content: LanguageMapContentId): AtomarLineRendering = {
    RenderingAsContainerTitle(fullInfo.signals.textSignal(content), 1)
  }

  def cardLineContent(workbookElement: WorkbookElement, cards: Seq[ElementCard]): Element = {
    div(
      cls := "element-cards",
      div(cls := "element-card-line label-line",
        cards.map(_.labelElement)),
      div(cls := "element-card-line content-line",
        cards.map(_.contentElement))
    )
  }

  def cardLine(fullInfo: FullInfo, workbookElement: WorkbookElement, cards: Seq[ElementCard]): AtomarLineRendering =
    basicLine(fullInfo, workbookElement, cardLineContent(workbookElement, cards), "element-card-grid")

  /** A card with `preview` on top and, below it, the button opening the fullscreen editor ([[openEditorButton]]). */
  def editorCard(fullInfo: FullInfo, headline: LanguageMapContentId, preview: DomElementCollection, openEditor: () => HtmlAppElement): ElementCard =
    ElementCard(fullInfo, headline, div(cls := "editor-card", children <-- preview.allElementsSignal,
      div(cls := "editor-card__actions", openEditorButton(fullInfo, openEditor))))

  /** The button opening the fullscreen editor. The editor is created on opening (`openEditor`), so it starts from the
    * current answer and is released when fullscreen closes.
    */
  def openEditorButton(fullInfo: FullInfo, openEditor: () => HtmlAppElement): Element =
    HtmlButtonElement.withTextLabel(fullInfo, InteractionEditorLabel.Editor("OpenEditor"),
      _ => fullInfo.displayControl.setFullscreen(openEditor())).getDomElement()

  /** A line holding only the [[editorCard]]. */
  def editorCardLine(fullInfo: FullInfo, workbookElement: WorkbookElement, headline: LanguageMapContentId, preview: DomElementCollection,
                     openEditor: () => HtmlAppElement): AtomarLineRendering =
    cardLine(fullInfo, workbookElement, List(editorCard(fullInfo, headline, preview, openEditor)))

  def basicLine(fullInfo: FullInfo, workbookElement: WorkbookElement, content: DomElementCollection, additionalCssString: String = ""): AtomarLineRendering = workbookElement match {
    case d: WorkbookDisplayElement => RenderingDisplayLine(d, content, additionalCssString)
    case s: WorkbookStructureElement[?] => RenderingStructureLine(s, content, additionalCssString)
    case i: WorkbookInteractionElement[? <: InteractionFormat] => RenderingInteractionLine(fullInfo, i, content, additionalCssString)
  }



}
