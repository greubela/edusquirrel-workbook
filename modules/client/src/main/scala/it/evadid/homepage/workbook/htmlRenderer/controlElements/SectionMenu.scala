package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.workbook.elements.structure.{LevelVariants, WorkbookLevel}
import it.evadid.homepage.control.info.interaction.ProgressStyle.cssClass
import it.evadid.workbook.reports.InteractionProgress
import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.workbook.htmlRenderer.controlElements.WorkbookJumpRail.Target
import it.evadid.workbook.abstractions.{WorkbookElement, WorkbookLabel}
import it.evadid.workbook.elements.structure.{ExerciseContainer, ExerciseSelection, Workbook, WorkbookSection}
import it.evadid.workbook.reports.GradedPart


/** The rail's section menu ([[RailMenu]]): its button shows the current section's number and task points, its flyout
  * lists every section with number, title and one point per task ([[WorkbookSection.tasks]]), coloured by the
  * progress of the task's interactions ([[InteractionProgress.of]]). A row selects its section, a point jumps to its
  * task ([[WorkbookJumpRail.show]]). A workbook with one section has no menu.
  */
private[controlElements] case class SectionMenu(fullInfo: FullInfo, workbook: Workbook) {

  private def sections: Seq[WorkbookSection] = workbook.sections

  private def selectSection(section: WorkbookSection): Unit =
    fullInfo.workbookNavigationControl.updateWorkbookConfig(_.copy(activeSection = Some(section)))

  private def isActive(section: WorkbookSection): Signal[Boolean] =
    fullInfo.signals.activeSection.map(_.exists(_.sectionId == section.sectionId)).distinct

  private val current: Signal[Option[WorkbookSection]] =
    fullInfo.signals.activeSection.map(_.flatMap(active => sections.find(_.sectionId == active.sectionId))).distinct

  /** A task's progress ([[InteractionProgress.ofTask]]). */
  private def progressSignal(task: WorkbookElement): Signal[InteractionProgress] =
    SectionMenu.progress(fullInfo, task)

  private def row(nr: Int, section: WorkbookSection, close: () => Unit): Element =
    SectionMenu.row(nr, fullInfo.signals.textSignal(section.metadata.sectionTitle), isActive(section), () => {
      selectSection(section)
      close()
    }, div(cls := "section-tasks", SectionMenu.taskPoints(fullInfo, workbook, section)))

  /** The current section's number and its task points, as the menu's button shows them. */
  private val face: Modifier[Button] = child <-- current.map {
    case Some(section) => span(cls := "section-menu__face",
      span(cls := "section-menu__number", workbook.sectionNumbers(section.sectionId).toString),
      span(cls := "rail-points", section.tasks.map(task => span(cls := "rail-point", cls("rail-point--optional") := SectionMenu.optional(task),
        cls <-- progressSignal(task).map(_.cssClass.toSeq)))))
    case None => span(cls := "section-menu__face", span(cls := "section-menu__number", "–"))
  }

  /** The menu, none with a single section. */
  val element: Option[Element] =
    Option.when(sections.length > 1)(RailMenu(fullInfo.signals.textSignal(WorkbookLabel.WorkbookNavigation("Sections")), "sections", face) { close =>
      SectionMenu.overview(fullInfo.signals.textSignal(WorkbookLabel.WorkbookNavigation("Sections")),
        sections.map(section => row(workbook.sectionNumbers(section.sectionId), section, close)))
    })
}

object SectionMenu {
  /** The flyout's list of section rows; the workbook editor's rail lists its draft's sections in it as well. */
  def overview(name: Signal[String], rows: Seq[Modifier[HtmlElement]]): Element =
    navTag(cls := "section-overview", aria.label <-- name, rows)

  /** A row of [[overview]]: number and title choose the section (`choose`), `after` follows them (the task points). */
  def row(nr: Int, sectionTitle: Signal[String], active: Signal[Boolean], choose: () => Unit, after: Modifier[HtmlElement]): Element =
    div(
      cls := "section-row",
      cls("section-row--current") <-- active,
      button(
        typ := "button",
        cls := "section-block",
        aria.current <-- active.map(isActive => if isActive then "step" else "false"),
        aria.label <-- sectionTitle.map(text => s"$nr $text"),
        span(cls := "section-block-number", nr.toString),
        span(cls := "section-block-title", text <-- sectionTitle),
        onClick --> (_ => choose())
      ),
      after
    )

  /** A task's progress from its graded parts' ([[InteractionProgress.of]]). The menu's points, the section graph and
    * an exercise selection's goal line read it.
    */
  private[htmlRenderer] def progress(fullInfo: FullInfo, task: WorkbookElement): Signal[InteractionProgress] =
    fullInfo.signals.level.flatMapSwitch(level => partProgresses(fullInfo, task, level).map(InteractionProgress.of(task, level, _))).distinct

  /** Whether all of a section's required tasks are correct; a section without any never is. */
  private[controlElements] def finished(fullInfo: FullInfo, section: WorkbookSection): Signal[Boolean] =
    Signal.combineSeq(section.requiredTasks.map(progress(fullInfo, _)))
      .map(progresses => progresses.nonEmpty && progresses.forall(_.correct)).distinct

  /** The progress of each of `task`'s graded parts at `level` ([[GradedPart.in]]: its interactions and stages), in order. */
  private[htmlRenderer] def partProgresses(fullInfo: FullInfo, task: WorkbookElement, level: WorkbookLevel): Signal[Seq[InteractionProgress]] =
    Signal.combineSeq(GradedPart.in(task, level).map(part => fullInfo.reporters.gradingFor(part).report.map(_.progress)))

  /** A section's task points of the page's own answers, each coloured by its [[progress]] and jumping to its task
    * ([[WorkbookJumpRail.show]]); the menu's rows and the header's section path ([[SectionPath]]) show them.
    */
  private[controlElements] def taskPoints(fullInfo: FullInfo, workbook: Workbook, section: WorkbookSection): Seq[Element] =
    taskPoints(fullInfo, workbook, section, progress(fullInfo, _), target => WorkbookJumpRail.show(fullInfo, target)())

  /** A section's task points, each coloured by `progressOf` its task and choosing it by `choose`; the class overview
    * shows a learner's ([[ClassOverview]]).
    */
  private[controlElements] def taskPoints(fullInfo: FullInfo, workbook: Workbook, section: WorkbookSection,
      progressOf: WorkbookElement => Signal[InteractionProgress], choose: Target => Unit): Seq[Element] = {
    section.tasks.map(task => taskPoint(fullInfo, workbook, section, task, progressOf(task), () => choose(Target(section, task))))
  }

  /** Whether `task` is an optional selection, whose point is dashed. */
  private[controlElements] def optional(task: WorkbookElement): Boolean = task match {
    case selection: ExerciseSelection => selection.optional
    case _ => false
  }

  /** A task's name: its container's number and title, or its section's title and place without one. */
  private[controlElements] def taskName(fullInfo: FullInfo, workbook: Workbook, section: WorkbookSection, task: WorkbookElement): Signal[String] = {
    def named(element: WorkbookElement): Signal[String] = element match {
      case container: ExerciseContainer =>
        val number = workbook.taskNumbers.get(container.elementId)
        fullInfo.signals.textSignal(container.containerTitle).map(text => (number.toSeq :+ text).mkString(" "))
      case selection: ExerciseSelection =>
        val number = workbook.taskNumbers.get(selection.elementId)
        fullInfo.signals.textSignal(selection.title).map(text => (number.toSeq :+ text).mkString(" "))
      // A task per level is named as the chosen level's variant.
      case variants: LevelVariants => fullInfo.signals.level.flatMapSwitch(level => named(variants.variant(level)))
      case _ => fullInfo.signals.textSignal(section.metadata.sectionTitle).map(text => s"$text ${section.tasks.indexOf(task) + 1}")
    }
    named(task)
  }

  /** A task's point, named by [[taskName]]. */
  private def taskPoint(fullInfo: FullInfo, workbook: Workbook, section: WorkbookSection, task: WorkbookElement,
      progress: Signal[InteractionProgress], choose: () => Unit): Element = {
    val name = taskName(fullInfo, workbook, section, task)
    button(
      typ := "button",
      cls := "section-task",
      // An optional selection's point is dashed: it never counts as open.
      cls("section-task--optional") := optional(task),
      cls <-- progress.map(_.cssClass.toSeq),
      aria.label <-- name,
      title <-- name,
      onClick --> (_ => choose())
    )
  }
}
