package it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.workbook.htmlRenderer.DomElementCollection
import it.evadid.workbook.elements.display.LabeledWorkbookElement
import it.evadid.workbook.elements.display.LabeledWorkbookElement.WorkbookLabel


case class RenderingWithLabel(fullInfo: FullInfo, workbookElement: LabeledWorkbookElement[?], containedElement: AtomarLineRendering, label: WorkbookLabel) extends AtomarLineRendering {

  private lazy val cssLabel: String = label.labelType.associatedCssString

  lazy val elementsWithoutContainer: DomElementCollection = {
    List(
      h3(
        cls := s"${cssLabel}__title labeled_container_label",
        text <-- fullInfo.signals.textSignal(label.contentId)
      ),
      div(
        cls := s"${cssLabel}__body labeled_container_content",
        children <-- containedElement.elementsWithoutContainer.allElementsSignal
      )
    )
  }

  /** The box; one for teachers only ([[it.evadid.workbook.elements.display.LabeledWorkbookElement.LabelType.teachersOnly]])
    * is hidden unless the account is a confirmed teacher. */
  override lazy val render: HtmlElement = {
    val box = RenderingDisplayLine(workbookElement, elementsWithoutContainer, s"$cssLabel exercise-instruction").render
    if label.labelType.teachersOnly then box.amend(hidden <-- fullInfo.signals.verifiedTeacher.map(!_)) else box
  }
}
