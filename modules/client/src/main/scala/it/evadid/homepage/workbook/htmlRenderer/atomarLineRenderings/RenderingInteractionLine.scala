package it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.workbook.htmlRenderer.DomElementCollection
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.{InteractionRail, InteractionRow, InteractionRows}
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.homepage.control.info.interaction.GradingReporter
import it.evadid.workbook.reports.GradedPart

/** The line of a graded part: an interaction, or a stage of a shared exercise ([[GradedPart]]), beside its rail
  * ([[InteractionRail]]), whose colour and rows report on the part's graders; `extraRows` are the rows its renderer adds, `embedded` the interaction inside its content that has no rail
  * ([[InteractionRows]]).
  */
case class RenderingInteractionLine[F <: InteractionFormat](
    fullInfo: FullInfo,
    part: GradedPart[F],
    content: DomElementCollection,
    additionalCssStr: String,
    extraRows: Seq[InteractionRow] = Nil,
    embedded: Option[WorkbookInteractionElement[? <: InteractionFormat]] = None
) extends AtomarLineRendering {

  lazy val gradingReporter: GradingReporter = fullInfo.reporters.gradingFor(part)
  lazy val rail: InteractionRail = InteractionRail(fullInfo,
    InteractionRows.of(fullInfo, part.interaction, gradingReporter, extraRows, embedded), gradingReporter.report.map(_.progress))

  override lazy val elementsWithoutContainer: DomElementCollection = createElementsWithoutContainer

  override lazy val render: Element = {
    div(
      cls := elementCssString + " " + interactionCssString,
      dataAttr("element-id") := part.element.elementId.text,
      rail.element,
      createElementsWithoutContainer
    )
  }

  private def createElementsWithoutContainer: Element = div(
    cls := interactionContentCssString + " " + additionalCssStr,
    children <-- content.allElementsSignal
  )
}
