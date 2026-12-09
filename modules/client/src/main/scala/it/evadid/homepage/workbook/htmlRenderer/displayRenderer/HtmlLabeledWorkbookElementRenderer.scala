package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import it.evadid.homepage.control.model.FullInfo

import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, RenderingWithLabel}
import it.evadid.homepage.workbook.htmlRenderer.{HtmlRenderFactory, HtmlWorkbookElement}
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.elements.display.LabeledWorkbookElement

case class HtmlLabeledWorkbookElementRenderer[T <: WorkbookElement](entry: LabeledWorkbookElement[T]) extends LineBasedRenderingFactory[LabeledWorkbookElement[T]]  {

  override protected def createRendering(fullInfo: FullInfo, workbookElement: LabeledWorkbookElement[T]): AtomarLineRendering = {
    val base: HtmlWorkbookElement[WorkbookElement, AtomarLineRendering] = HtmlRenderFactory.renderWorkbookElement(fullInfo, workbookElement.baseElement)
    RenderingWithLabel(fullInfo, workbookElement, base.rendering, workbookElement.label)
  }

}

/*
object HtmlInstructionLabeledPairRenderer extends HtmlRenderFactory[LabeledInstructionElement] {



}*/
