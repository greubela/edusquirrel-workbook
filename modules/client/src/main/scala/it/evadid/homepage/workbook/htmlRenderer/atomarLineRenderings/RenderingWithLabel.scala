package it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.workbook.htmlRenderer.DomElementCollection
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.elements.display.LabeledWorkbookElement.WorkbookLabel


case class RenderingWithLabel(fullInfo: FullInfo, workbookElement: WorkbookElement, containedElement: AtomarLineRendering, label: WorkbookLabel) extends AtomarLineRendering {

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
    * is hidden outside the teacher mode. */
  override lazy val render: Element = {
    val line = AtomarLineRendering.basicLine(fullInfo, workbookElement, elementsWithoutContainer, s"$cssLabel exercise-instruction").render
    line match {
      case box: HtmlElement if label.labelType.teachersOnly => box.amend(hidden <-- fullInfo.signals.teacherMode.map(!_))
      case _ => line
    }
  }
}

