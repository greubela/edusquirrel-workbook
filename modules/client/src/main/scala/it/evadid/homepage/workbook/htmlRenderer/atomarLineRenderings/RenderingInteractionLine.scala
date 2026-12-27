package it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.workbook.htmlRenderer.DomElementCollection
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.{InteractionFeedbackPanel, InteractionInfoPanel}
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.homepage.control.info.interaction.GradingReporter
import it.evadid.workbook.reports.GradedPart

/** The line of a graded part: an interaction, or a stage of a shared exercise ([[GradedPart]]), whose strip and feedback
  * report on the part's graders.
  */
case class RenderingInteractionLine[F <: InteractionFormat](
    fullInfo: FullInfo,
    part: GradedPart[F],
    content: DomElementCollection,
    additionalCssStr: String,
    ownFeedback: Boolean = false
) extends AtomarLineRendering {

  private def interactionElement: WorkbookInteractionElement[F] = part.interaction

  lazy val gradingReporter: GradingReporter = fullInfo.reporters.gradingFor(part)
  lazy val interactionInfoPanel: InteractionInfoPanel[F] = InteractionInfoPanel(fullInfo, interactionElement, gradingReporter)

  override lazy val elementsWithoutContainer: DomElementCollection = createElementsWithoutContainer

  /** Every interaction with grading or hints shows the shared feedback panel below its content, unless its content holds
    * its own hint and check controls (`ownFeedback`).
    */
  private lazy val feedbackPanel: Option[Element] =
    Option.when(!ownFeedback && (gradingReporter.isGradingSupported || gradingReporter.isScaffoldingSupported))(
      InteractionFeedbackPanel(fullInfo, interactionElement, gradingReporter).getDomElement())

  override lazy val render: Element = {
    div(
      cls := elementCssString + " " + interactionCssString,
      dataAttr("element-id") := part.element.elementId.text,
      interactionInfoPanel.getDomElement(),
      createElementsWithoutContainer
    )
  }

  private def createElementsWithoutContainer: Element = div(
    cls := interactionContentCssString + " " + additionalCssStr, //
    cls("interaction-element-content--with-feedback") := feedbackPanel.nonEmpty,
    children <-- content.allElementsSignal.map(_ ++ feedbackPanel.toList)
  )


}

