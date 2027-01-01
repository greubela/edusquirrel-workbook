package it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.BooleanAsAttrPresenceCodec
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.predictRun.PredictRunInteraction
import it.evadid.homepage.workbook.htmlRenderer.DomElementCollection
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.{InteractionRail, InteractionRow, InteractionRows}
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.homepage.control.info.interaction.GradingReporter
import it.evadid.workbook.reports.GradedPart

/** The line of a graded part: an interaction, or a stage of a shared exercise ([[GradedPart]]), beside its rail
  * ([[InteractionRail]]), whose colour and rows report on the part's graders; `extraRows` are the rows its renderer adds
  * ([[InteractionRows]]). The line of a prediction whose program was run ([[PredictRunInteraction]]) is inert: it is
  * shown, but nothing in it, its rail included, can be used.
  */
case class RenderingInteractionLine[F <: InteractionFormat](
    fullInfo: FullInfo,
    part: GradedPart[F],
    content: DomElementCollection,
    additionalCssStr: String,
    extraRows: Seq[InteractionRow] = Nil
) extends AtomarLineRendering {

  lazy val gradingReporter: GradingReporter = fullInfo.reporters.gradingFor(part)
  lazy val rail: InteractionRail = InteractionRail(fullInfo,
    InteractionRows.of(fullInfo, part.interaction, gradingReporter, extraRows), gradingReporter.report.map(_.progress))

  /** Whether a program this part's answer predicts was run. */
  private def settled: Signal[Boolean] = {
    val runs = fullInfo.current.workbookInfo.toSeq.flatMap(_.loadedWorkbook.contentReferences.runsPredictedBy(part.interaction.elementId))
    Signal.combineSeq(runs.map(fullInfo.interactions.answerSignal(_))).map(_.contains(true)).distinct
  }

  override lazy val elementsWithoutContainer: DomElementCollection = createElementsWithoutContainer

  override lazy val render: Element = {
    div(
      cls := elementCssString + " " + interactionCssString,
      dataAttr("element-id") := part.element.elementId.text,
      htmlAttr("inert", BooleanAsAttrPresenceCodec) <-- settled,
      rail.element,
      createElementsWithoutContainer
    )
  }

  private def createElementsWithoutContainer: Element = div(
    cls := interactionContentCssString + " " + additionalCssStr,
    children <-- content.allElementsSignal
  )
}
