package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.workbook.abstractions.WorkbookLabel

import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.homepage.control.model.FullInfo

import it.evadid.workbook.session.AllWorkbookInfo
import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveHtmlElement
import it.evadid.core.datastructures.user.AllUserInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.HtmlButtonElement
import it.evadid.homepage.webElements.basic.HtmlButtonElement.ButtonConfig
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import org.scalajs.dom.HTMLDivElement

case class HtmlWorkbookBodyElement(fullInfo: FullInfo, workbook: AllWorkbookInfo, user: AllUserInfo) extends HtmlAppElement {

  val domElement: ReactiveHtmlElement[HTMLDivElement] = div(
    cls := "workbook-body",
    WorkbookJumpRail(fullInfo, workbook.loadedWorkbook).getDomElement(),
    children <-- fullInfo.signals.activeSection.distinct.map(sectionContainer(workbook.loadedWorkbook, _))
  )

  override def getDomElement(): L.Element = domElement

  private def createDomSectionContent(workbookSection: WorkbookSection): Seq[Element] =
    workbookSection.sectionContent.map(HtmlRenderFactory.render(fullInfo, _)).map(_.getDomElement())

  private def sectionContainer(workbook: Workbook, currentlyActiveSection: Option[WorkbookSection]): Seq[Element] = currentlyActiveSection.match {
    case Some(s) => createDomSectionContent(s) ++ createDomSectionNavigation(workbook, s)
    case None => List(span(text <-- fullInfo.signals.textSignal(WorkbookLabel.WorkbookNavigation("NoSectionSelected"))))
  }

  private def createDomSectionNavigation(workbook: Workbook, currentSection: WorkbookSection): Seq[Element] = {
    val sectionIndex: Int = workbook.sections.indexOf(currentSection)
    if (sectionIndex < 0) return List()

    val prevSection: Option[WorkbookSection] = if (sectionIndex > 0) Some(workbook.sections(sectionIndex - 1)) else None
    val nextSection: Option[WorkbookSection] = if (sectionIndex < workbook.sections.size - 1) Some(workbook.sections(sectionIndex + 1)) else None

    val buttonPrev: HtmlButtonElement = HtmlButtonElement.withTextLabel(fullInfo, WorkbookLabel.WorkbookNavigation("PreviousSection"), _ => fullInfo.workbookNavigationControl.updateWorkbookConfig(_.copy(activeSection = prevSection)), ButtonConfig(prevSection.nonEmpty, List()))
    val buttonNext: HtmlButtonElement = HtmlButtonElement.withTextLabel(fullInfo, WorkbookLabel.WorkbookNavigation("NextSection"), _ => fullInfo.workbookNavigationControl.updateWorkbookConfig(_.copy(activeSection = nextSection)), ButtonConfig(nextSection.nonEmpty, List()))

    List(
      div(
        cls := "section-navigation",
        buttonPrev.getDomElement(),
        buttonNext.getDomElement()
      )
    )
  }

}
