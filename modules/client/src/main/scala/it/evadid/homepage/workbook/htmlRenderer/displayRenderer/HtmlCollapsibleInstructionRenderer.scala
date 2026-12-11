package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.TextFormat
import it.evadid.core.datastructures.language.{LanguageMapContent, WorkbookContent}
import it.evadid.homepage.webElements.basic.Collapsible
import it.evadid.homepage.workbook.htmlRenderer.InlineMarkdown
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.elements.display.CollapsibleInstructionElement

/** An instruction whose title expands and collapses its text ([[Collapsible]]). Both keep their declared format: the
  * text as any authored content ([[LanguageMapContentView]]), the one-line title as inline Markdown when it is Markdown.
  */
object HtmlCollapsibleInstructionRenderer extends LineBasedRenderingFactory[CollapsibleInstructionElement] {

  override protected def createRendering(fullInfo: FullInfo, workbookElement: CollapsibleInstructionElement): AtomarLineRendering = {
    val title = fullInfo.signals.contentSignal(WorkbookContent(workbookElement.titleLabel))
    val dom: HtmlElement = Collapsible(initiallyExpanded = !workbookElement.initiallyCollapsed).section(
      span(child <-- title.map {
        case LanguageMapContent.Text(text, TextFormat.Markdown) => InlineMarkdown.element(Val(text))
        case other => span(other.asString)
      }),
      LanguageMapContentView(fullInfo, workbookElement.bodyContent))
    dom.amend(cls := "collapsible-instruction")
    AtomarLineRendering.basicLine(fullInfo, workbookElement, dom, "collapsible-instruction")
  }
}
