package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.workbook.abstractions.WorkbookLabel

import it.evadid.homepage.control.model.FullInfo

import it.evadid.workbook.session.AllWorkbookInfo
import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveHtmlElement
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.HtmlButtonElement
import it.evadid.homepage.webElements.basic.ButtonState
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import org.scalajs.dom.HTMLDivElement

case class HtmlWorkbookBodyElement(fullInfo: FullInfo, workbook: AllWorkbookInfo) extends HtmlAppElement {

  val domElement: ReactiveHtmlElement[HTMLDivElement] = div(
    cls := "workbook-body",
    WorkbookJumpRail(fullInfo, workbook.loadedWorkbook).getDomElement(),
    children <-- fullInfo.signals.activeSection.distinct.map(sectionContainer(workbook.loadedWorkbook, _))
  )

  override def getDomElement(): L.Element = domElement

  /** The section's heading: its number, as the progress path shows it, above its title. */
  private def sectionHeading(workbook: Workbook, section: WorkbookSection): Element = headerTag(
    cls := "section-heading",
    span(cls := "section-heading-number", text <-- fullInfo.signals.textSignal(WorkbookLabel.WorkbookNavigation("Section"))
      .map(label => s"$label ${workbook.sectionNumbers(section.sectionId)}")),
    h2(cls := "section-heading-title", text <-- fullInfo.signals.textSignal(section.metadata.sectionTitle))
  )

  private def createDomSectionContent(workbook: Workbook, workbookSection: WorkbookSection): Seq[Element] =
    sectionHeading(workbook, workbookSection) +: workbookSection.sectionContent.map(HtmlRenderFactory.render(fullInfo, _)).map(_.getDomElement())

  private def sectionContainer(workbook: Workbook, currentlyActiveSection: Option[WorkbookSection]): Seq[Element] = currentlyActiveSection.match {
    case Some(s) => createDomSectionContent(workbook, s) ++ createDomSectionNavigation(workbook, s)
    case None => List(span(text <-- fullInfo.signals.textSignal(WorkbookLabel.WorkbookNavigation("NoSectionSelected"))))
  }

  private def createDomSectionNavigation(workbook: Workbook, currentSection: WorkbookSection): Seq[Element] = {
    val sectionIndex: Int = workbook.sections.indexOf(currentSection)
    if (sectionIndex < 0) return List()

    val prevSection: Option[WorkbookSection] = if (sectionIndex > 0) Some(workbook.sections(sectionIndex - 1)) else None
    val nextSection: Option[WorkbookSection] = if (sectionIndex < workbook.sections.size - 1) Some(workbook.sections(sectionIndex + 1)) else None

    val buttonPrev: HtmlButtonElement = HtmlButtonElement.withTextLabel(fullInfo, WorkbookLabel.WorkbookNavigation("PreviousSection"), _ => fullInfo.workbookNavigationControl.updateWorkbookConfig(_.copy(activeSection = prevSection)), Val(ButtonState(visible = prevSection.nonEmpty)))
    val buttonNext: HtmlButtonElement = HtmlButtonElement.withTextLabel(fullInfo, WorkbookLabel.WorkbookNavigation("NextSection"), _ => fullInfo.workbookNavigationControl.updateWorkbookConfig(_.copy(activeSection = nextSection)), Val(ButtonState(visible = nextSection.nonEmpty)))

    List(
      div(
        cls := "section-navigation",
        buttonPrev.getDomElement(),
        buttonNext.getDomElement()
      )
    )
  }

}
