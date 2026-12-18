package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import it.evadid.core.datastructures.language.WorkbookContent

import it.evadid.workbook.abstractions.{InteractionEditorLabel, WorkbookLabel}

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.info.interaction.GradingReporter
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlTabElement, HtmlTabbedElement, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.ElementCard
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.editorSidePanel.InteractionInfoSidebar
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookDisplayElement, WorkbookInteractionElement}

/** The grading-related side panel of a fullscreen editor ([[EditorGradingSideTab]]): the task on top, then the task's
  * modules (previews, replays; several share one card as tabs, so only the chosen one takes room), then the
  * interaction's hints and, below them, its checks, each in a card of its own; task, hints and checks collapse. The check
  * bar (Check and the overall result) closes the panel and stays in view while the panel scrolls. `modulesReset` returns the
  * modules to the first one, such as a code change leaving the step replay for the comparison.
  */
final case class GradingSidePanel[F <: InteractionFormat](
    fullInfo: FullInfo,
    interaction: WorkbookInteractionElement[F],
    associatedInstruction: Option[WorkbookDisplayElement],
    gradingReporter: GradingReporter,
    additionalModules: Seq[ElementCard],
    modulesReset: EventStream[Unit] = EventStream.empty
) extends HtmlAppElement {

  private def instructionCard: Option[Element] = associatedInstruction.map { displayElement =>
    val rendered = HtmlRenderFactory.renderWorkbookElement(fullInfo, displayElement).rendering.elementsWithoutContainer
    ElementCard(fullInfo, WorkbookContent(InteractionEditorLabel.Editor("SidePanelInstructionTitle")), rendered, collapsible = true).getDomElement()
  }

  /** One module as a tab, keyed by its place: its headline is the caption, its content the panel. */
  private def moduleTab(card: ElementCard, index: Int): HtmlTabElement[Unit] = new HtmlTabElement[Unit] {
    override def tabKey: String = s"module-$index"

    override def caption(context: Unit): Signal[String] = fullInfo.signals.textSignal(card.headline)

    override def icon: UiIcon = card.icon.getOrElse(UiIcon.Outline)

    override def content(context: Unit): HtmlAppElement =
      HtmlAppElement(card.contentWithoutLabel)
  }

  private def modules: Option[Element] = additionalModules match {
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

  private lazy val feedback = InteractionInfoSidebar(fullInfo, interaction, gradingReporter)

  /** Nothing to show: no task, no modules, and the interaction offers neither hints nor checks. */
  def isEmpty: Boolean =
    associatedInstruction.isEmpty && additionalModules.isEmpty && !gradingReporter.isScaffoldingSupported && !gradingReporter.isGradingSupported

  override def getDomElement(): Element =
    div(cls := "grading-side-panel",
      instructionCard,
      modules,
      // Hints first; the checks below them. Both collapse like the task.
      feedback.hints.map(part => ElementCard(fullInfo, WorkbookContent(WorkbookLabel.FeedbackPanel("ScaffoldingTitle")), part, collapsible = true).getDomElement()),
      feedback.checks.map(part => ElementCard(fullInfo, WorkbookContent(WorkbookLabel.FeedbackPanel("GradingTitle")), part, collapsible = true).getDomElement()),
      feedback.checkBar)
}
