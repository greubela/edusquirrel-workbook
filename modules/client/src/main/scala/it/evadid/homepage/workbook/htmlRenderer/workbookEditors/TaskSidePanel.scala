package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.info.interaction.GradingReporter
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlTabElement, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.ElementCard
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.InteractionRows
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.DerivedContentView
import it.evadid.workbook.abstractions.{InteractionEditorLabel, InteractionFormat, WorkbookDisplayElement, WorkbookInteractionElement}
import it.evadid.workbook.elements.WorkbookContent

/** What a fullscreen editor shows of its task beside it ([[TaskEditorShell]]): the task as the first tab, the
  * instruction (`instruction`) and the task's `modules` (views of the task, such as the drawing a find-line task asks
  * about) one below the other, each a card that collapses; then the interaction's rows ([[InteractionRows.side]]),
  * whose tests draw their views from `sources`: the checks where `checks` puts them, the hints as a tab.
  */
final case class TaskSidePanel[F <: InteractionFormat](
    fullInfo: FullInfo,
    interaction: WorkbookInteractionElement[F],
    instruction: Option[WorkbookDisplayElement],
    gradingReporter: GradingReporter,
    modules: Seq[ElementCard],
    sources: DerivedContentView.Sources,
    checks: TaskSidePanel.Checks
) {
  private val rows = InteractionRows.side(fullInfo, interaction, gradingReporter,
    content => DerivedContentView(sources, content.view, fullInfo.signals.textSignal(content.label)))

  private val hasTask = instruction.nonEmpty || modules.nonEmpty

  // Only a task's tab can hold the checks; without one they keep their own.
  private val checksInTask = rows.checks.filter(_ => hasTask && checks == TaskSidePanel.Checks.InTask)

  private def instructionCard: Option[ElementCard] = instruction.map { displayElement =>
    val rendered = HtmlRenderFactory.renderWorkbookElement(fullInfo, displayElement).rendering.elementsWithoutContainer
    ElementCard(fullInfo, WorkbookContent(TaskSidePanel.title), rendered, collapsible = true)
  }

  private def cards: Seq[ElementCard] = instructionCard.toSeq ++ modules.map(_.copy(collapsible = true))

  /** The task's tab, if there is an instruction or a module: its cards, below them the checks where they stand there. */
  def task: Option[HtmlTabElement[Any]] = Option.when(hasTask)(new HtmlTabElement[Any] {
    override def tabKey: String = TaskSidePanel.key

    override def caption(context: Any): Signal[String] = fullInfo.signals.textSignal(TaskSidePanel.title)

    override def icon: UiIcon = UiIcon.Instruction

    override def mark: Modifier[HtmlElement] = checksInTask.fold(emptyMod)(_.mark)

    override def content(context: Any): HtmlAppElement =
      HtmlAppElement(div(cls := "task-side-panel__task", cards.map(_.getDomElement()), checksInTask.map(_.panel())))
  })

  /** The interaction's checks, unless they stand in the task's tab, and its hints as tabs. */
  lazy val tabs: Seq[HtmlTabElement[Any]] = rows.checks.filter(_ => checksInTask.isEmpty).map(_.tab).toSeq ++ rows.hints
}

object TaskSidePanel {
  val key: String = "task"

  private val title = InteractionEditorLabel.Editor("SidePanelInstructionTitle")

  /** Where an editor's checks stand: in a tab of their own, or in the task's tab below its cards (a task whose one
    * view and one check belong together, such as find-line). Without a task's tab they always have their own.
    */
  enum Checks {
    case OwnTab, InTask
  }
}
