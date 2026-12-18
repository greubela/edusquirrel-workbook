package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.homepage.control.info.interaction.ProgressStyle.cssClass
import it.evadid.workbook.reports.InteractionProgress
import it.evadid.homepage.control.model.FullInfo

import it.evadid.workbook.session.AllWorkbookInfo
import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.workbook.htmlRenderer.controlElements.WorkbookJumpRail.Target
import it.evadid.workbook.abstractions.{WorkbookElement, WorkbookLabel}
import it.evadid.workbook.elements.structure.{ExerciseContainer, WorkbookSection}


/** The header's progress path: each section as an oval holding one point per task ([[WorkbookSection.tasks]]), coloured
  * by the least progress of the task's interactions ([[InteractionProgress.least]]); a point jumps to its task
  * ([[WorkbookJumpRail.show]]). Below the oval its number, for the current section followed by as much of its title as
  * fits; the section's button carries number and title as its accessible name, and the whole title shows as a popup
  * on hover or focus. The sections stand column by column as the workbook's `SectionLayout` gives them.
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

  private def progressSignal(task: WorkbookElement): Signal[InteractionProgress] =
    Signal.combineSeq(task.allInteractionsInThisInstance.map(interaction =>
        fullInfo.reporters.reportersFor(interaction).grading.report.map(_.progress)))
      .map(InteractionProgress.least).distinct

  /** A task's point, named by its container's number and title, or by its section's title and place without one. */
  private def taskPoint(section: WorkbookSection, sectionTitle: Signal[String], task: WorkbookElement, index: Int): Element = {
    val name = task match {
      case container: ExerciseContainer =>
        val number = workbook.loadedWorkbook.taskNumbers.get(container.elementId)
        fullInfo.signals.textSignal(container.containerTitle).map(text => (number.toSeq :+ text).mkString(" "))
      case _ => sectionTitle.map(text => s"$text ${index + 1}")
    }
    button(
      typ := "button",
      cls := "section-task",
      cls <-- progressSignal(task).map(_.cssClass.toSeq),
      aria.label <-- name,
      title <-- name,
      onClick --> (_ => WorkbookJumpRail.show(fullInfo, Target(section, task))())
    )
  }

  private def sectionToElement(nr: Int, section: WorkbookSection): Element = {
    val sectionTitle = fullInfo.signals.textSignal(section.metadata.sectionTitle)
    val active = isSectionActiveSignal(section)
    div(
      cls := "section-slot",
      cls("active") <-- active,
      // Clicking the oval beside its points selects the section too; keyboards reach it through the button below.
      div(
        cls := "section-tasks framed-choice",
        cls("framed-choice--chosen") <-- active,
        inContext(oval => onClick.filter(_.target == oval.ref) --> (_ => selectSection(section))),
        section.tasks.zipWithIndex.map((task, index) => taskPoint(section, sectionTitle, task, index))
      ),
      button(
        typ := "button",
        cls := "section-block",
        cls("active") <-- active,
        aria.current <-- active.map(isActive => if isActive then "step" else "false"),
        aria.label <-- sectionTitle.map(text => s"$nr $text"),
        span(cls := "section-block-label",
          span(cls := "section-block-number", nr.toString),
          span(cls := "section-block-title", text <-- sectionTitle.map(text => s" · $text"))),
        span(cls := "section-block-description", text <-- sectionTitle),
        onClick --> { _ => selectSection(section) },
      )
    )
  }

  override def getDomElement(): L.Element = {
    val numbers = workbook.loadedWorkbook.sectionNumbers
    navTag(
      cls := "section-overview",
      aria.label <-- fullInfo.signals.textSignal(WorkbookLabel.WorkbookNavigation("Sections")),
      if (sections.length <= 1) Seq.empty[Element]
      else workbook.loadedWorkbook.metadata.sectionLayout.columns(sections).map(column =>
        div(cls := "section-overview-column", column.map(section => sectionToElement(numbers(section.sectionId), section))))
    )
  }
}
