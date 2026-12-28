package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.info.interaction.GradingReporter
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlTabElement, HtmlTabbedElement, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.ElementCard
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.InteractionRows
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.DerivedContentView
import it.evadid.workbook.abstractions.{InteractionEditorLabel, InteractionFormat, WorkbookDisplayElement, WorkbookInteractionElement}
import it.evadid.workbook.elements.WorkbookContent

/** What a fullscreen editor shows of its task beside it ([[TaskEditorShell]]): on top the task (`instruction`) and the
  * task's `modules` (views of the task, such as the drawing a find-line task asks about; several share one card as
  * tabs), each a card that collapses; below them the interaction's rows as tabs ([[InteractionRows.sideTabs]]), whose
  * tests draw their views from `sources`. `modulesReset` returns the modules to the first one.
  */
final case class TaskSidePanel[F <: InteractionFormat](
    fullInfo: FullInfo,
    interaction: WorkbookInteractionElement[F],
    instruction: Option[WorkbookDisplayElement],
    gradingReporter: GradingReporter,
    modules: Seq[ElementCard],
    sources: DerivedContentView.Sources,
    modulesReset: EventStream[Unit] = EventStream.empty
) {
  private def instructionCard: Option[Element] = instruction.map { displayElement =>
    val rendered = HtmlRenderFactory.renderWorkbookElement(fullInfo, displayElement).rendering.elementsWithoutContainer
    ElementCard(fullInfo, WorkbookContent(InteractionEditorLabel.Editor("SidePanelInstructionTitle")), rendered, collapsible = true).getDomElement()
  }

  /** One module as a tab, keyed by its place: its headline is the caption, its content the panel. */
  private def moduleTab(card: ElementCard, index: Int): HtmlTabElement[Unit] = new HtmlTabElement[Unit] {
    override def tabKey: String = s"module-$index"

    override def caption(context: Unit): Signal[String] = fullInfo.signals.textSignal(card.headline)

    override def icon: UiIcon = card.icon.getOrElse(UiIcon.Outline)

    override def content(context: Unit): HtmlAppElement = HtmlAppElement(card.contentWithoutLabel)
  }

  private def modulesCard: Option[Element] = modules match {
    case Seq() => None
    case Seq(single) => Some(single.getDomElement())
    case several =>
      val tabs = several.zipWithIndex.map(moduleTab)
      val chosen = Var(tabs.headOption)
      Some(div(cls := "element-card side-panel-previews", modulesReset.mapTo(tabs.headOption) --> chosen.writer,
        HtmlTabbedElement(Val(tabs), (), chosen.signal, tab => chosen.set(Some(tab)),
          fullInfo.signals.textSignal(InteractionEditorLabel.Editor("SidePanelPreviews")))
          .element(panelModifiers = Seq(cls := "side-panel-previews__panel"))))
  }

  /** The task and its modules, if there is any. */
  def task: Option[Element] = Option.when(instruction.nonEmpty || modules.nonEmpty)(div(cls := "task-side-panel__task", instructionCard, modulesCard))

  /** The interaction's checks and hints as tabs. */
  lazy val tabs: Seq[HtmlTabElement[Any]] = InteractionRows.sideTabs(fullInfo, interaction, gradingReporter,
    content => DerivedContentView(sources, content.view, fullInfo.signals.textSignal(content.label)))
}
