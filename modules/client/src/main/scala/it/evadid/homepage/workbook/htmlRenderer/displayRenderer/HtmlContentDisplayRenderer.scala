package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.elements.display.ContentDisplay

/** Shows a [[ContentDisplay]] as its entry declares: text in its format, code in the selected programming language. */
object HtmlContentDisplayRenderer extends LineBasedRenderingFactory[ContentDisplay] {
  override protected def createRendering(fullInfo: FullInfo, workbookElement: ContentDisplay): AtomarLineRendering =
    AtomarLineRendering.basicLine(fullInfo, workbookElement, Val(List(LanguageMapContentView(fullInfo, workbookElement.content))))
}
