package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.Collapsible
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.elements.display.CollapsibleInstructionElement

/** An instruction whose title expands and collapses its text ([[Collapsible]]). */
object HtmlCollapsibleInstructionRenderer extends LineBasedRenderingFactory[CollapsibleInstructionElement] {

  override protected def createRendering(fullInfo: FullInfo, workbookElement: CollapsibleInstructionElement): AtomarLineRendering = {
    val helper = laminarHelper(fullInfo)
    val dom: HtmlElement = Collapsible(initiallyExpanded = !workbookElement.initiallyCollapsed).section(
      span(child.text <-- helper.plaintextStringSignal(workbookElement.titleLabel)),
      p(child.text <-- helper.plaintextStringSignal(workbookElement.bodyContent)))
    dom.amend(cls := "collapsible-instruction")
    AtomarLineRendering.basicLine(fullInfo, workbookElement, dom, "collapsible-instruction")
  }
}
