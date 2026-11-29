package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.elements.display.{CodeDisplay, TextDisplay}

/** Shows a [[TextDisplay]] in the format of the current language's entry. */
object HtmlTextDisplayRenderer extends LineBasedRenderingFactory[TextDisplay] {
  override protected def createRendering(fullInfo: FullInfo, workbookElement: TextDisplay): AtomarLineRendering =
    AtomarLineRendering.basicLine(fullInfo, workbookElement, Val(List(LanguageMapContentView(fullInfo, workbookElement.content))))
}

/** Shows a [[CodeDisplay]] in the selected programming language. */
object HtmlCodeDisplayRenderer extends LineBasedRenderingFactory[CodeDisplay] {
  override protected def createRendering(fullInfo: FullInfo, workbookElement: CodeDisplay): AtomarLineRendering =
    AtomarLineRendering.basicLine(fullInfo, workbookElement,
      Val(List(div(cls := "code-display", LanguageMapContentView(fullInfo, workbookElement.content)))))
}
