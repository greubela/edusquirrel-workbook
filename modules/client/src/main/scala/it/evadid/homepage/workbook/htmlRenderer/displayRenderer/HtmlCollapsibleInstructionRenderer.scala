package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.WorkbookContent
import it.evadid.homepage.webElements.basic.Collapsible
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.elements.display.CollapsibleInstructionElement

/** An instruction whose title expands and collapses its text ([[Collapsible]]). Both keep their declared format: the
  * text as any authored content ([[WorkbookContentView]]), the title in one line ([[WorkbookContentView.inlineText]]).
  */
object HtmlCollapsibleInstructionRenderer extends LineBasedRenderingFactory[CollapsibleInstructionElement] {

  override protected def createRendering(fullInfo: FullInfo, workbookElement: CollapsibleInstructionElement): AtomarLineRendering = {
    val dom: HtmlElement = Collapsible(initiallyExpanded = !workbookElement.initiallyCollapsed).section(
      WorkbookContentView(fullInfo, WorkbookContent(workbookElement.titleLabel), inline = true),
      WorkbookContentView(fullInfo, workbookElement.bodyContent))
    dom.amend(cls := "collapsible-instruction")
    AtomarLineRendering.basicLine(fullInfo, workbookElement, dom, "collapsible-instruction")
  }
}
