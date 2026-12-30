package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.elements.display.ColumnPanel

/** The columns side by side, equally wide, each labelled transition as an arrow only as wide as its label between them. */
object HtmlColumnPanelRenderer extends LineBasedRenderingFactory[ColumnPanel] {
  override protected def createRendering(fullInfo: FullInfo, workbookElement: ColumnPanel): AtomarLineRendering =
    AtomarLineRendering.basicLine(fullInfo, workbookElement, div(
      cls := "workbook-column-panel",
      workbookElement.columns.zipWithIndex.flatMap { (element, index) =>
        div(cls := "workbook-column-panel__column", HtmlRenderFactory.render(fullInfo, element).rendering.getDomElement()) ::
          workbookElement.transitionAfter(index).map(label => div(cls := "workbook-column-panel__transition",
            span(text <-- fullInfo.signals.textSignal(label)), span(cls := "workbook-column-panel__arrow", aria.hidden := true, "→"))).toList
      }
    ))
}
