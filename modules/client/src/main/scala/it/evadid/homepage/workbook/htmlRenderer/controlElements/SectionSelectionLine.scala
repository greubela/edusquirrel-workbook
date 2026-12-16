package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.homepage.control.info.interaction.InteractionProgress
import it.evadid.homepage.control.model.FullInfo

import it.evadid.workbook.session.AllWorkbookInfo
import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.workbook.abstractions.WorkbookLabel
import it.evadid.workbook.elements.structure.WorkbookSection


/** The header's section overview: each section as its number, placed by the workbook's `SectionLayout`; its title is
  * the button's accessible name and shows as a popup on hover or focus. Each number is coloured by the least progress
  * of the section's interactions ([[InteractionProgress.least]]).
  */
private case class SectionSelectionLine(fullInfo: FullInfo, workbook: AllWorkbookInfo) extends HtmlAppElement {

  private def sections: Seq[WorkbookSection] = workbook.loadedWorkbook.sections

  private def selectSection(section: WorkbookSection): Unit = {
    fullInfo.workbookNavigationControl.updateWorkbookConfig(_.copy(activeSection = Some(section)))
  }

  private def isSectionActiveSignal(section: WorkbookSection): Signal[Boolean] = {
    fullInfo.signals.workbook.map(allWorkbookInfo => {
      allWorkbookInfo.exists(curInfo => curInfo.config.activeSection.contains(section))
    })
  }

  private def sectionProgressSignal(section: WorkbookSection): Signal[InteractionProgress] =
    Signal.combineSeq(section.allInteractionsInThisInstance.map(interaction =>
        fullInfo.reporters.reportersFor(interaction).grading.report.map(_.progress)))
      .map(InteractionProgress.least).distinct

  private def sectionToElement(nr: Int, section: WorkbookSection): Element = {
    val title = fullInfo.signals.textSignal(section.metadata.sectionTitle)
    val cell = workbook.loadedWorkbook.metadata.sectionLayout.cellOf(section, nr)
    val active = isSectionActiveSignal(section)
    button(
      typ := "button",
      cls := "section-block",
      cls("active") <-- active,
      cls <-- sectionProgressSignal(section).map(_.cssClass.toSeq),
      aria.current <-- active.map(isActive => if isActive then "step" else "false"),
      aria.label <-- title.map(text => s"$nr $text"),
      cell.map(at => styleAttr := s"grid-column: ${at.column}; grid-row: ${at.row}"),
      span(cls := "section-block-number", nr.toString),
      span(cls := "section-block-description", text <-- title),
      onClick --> { _ => selectSection(section) },
    )
  }

  override def getDomElement(): L.Element = navTag(
    cls := "section-overview",
    aria.label <-- fullInfo.signals.textSignal(WorkbookLabel.WorkbookNavigation("Sections")),
    if (sections.length <= 1) Seq.empty[Element] else sections.zipWithIndex.map((section, nr) => sectionToElement(nr, section))
  )
}
