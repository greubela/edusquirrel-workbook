package it.evadid.workbook.interactions.plot

import it.evadid.core.util.error.SerializedException

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionFormat.CoordinatePlotInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import it.evadid.workbook.interactions.plot.*

/** A learner-authored graph. Bounds validate the answer; they do not grade a hypothesis. */
case class CoordinatePlotInteraction(elementId: ElementId, title: LanguageMapContentId,
    xLabel: LanguageMapContentId, yLabel: LanguageMapContentId, xAxis: PlotAxis, yAxis: PlotAxis)
  extends WorkbookInteractionElement[CoordinatePlotInteractionFormat.type] {

  override val defaultValue = PlotAnswer()
  override lazy val childrenOfThisElement = Nil
  override val associatedFactory = CoordinatePlotInteraction.factory

  override def validateState(value: PlotAnswer): Unit = {
    checked(value);
    ()
  }

  def checked(answer: PlotAnswer): PlotAnswer = {
    require(answer.points.forall(p => xAxis.contains(p.x) && yAxis.contains(p.y)), "Points must be within the plot axes")
    answer.copy(points = answer.points.sortBy(_.x))
  }

  def put(answer: PlotAnswer, point: PlotPoint): PlotAnswer = checked(checked(answer).put(point))

}

object CoordinatePlotInteraction {

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[CoordinatePlotInteraction] {
    override protected val constructorFieldOrder = List("elementId", "title", "xLabel", "yLabel", "xAxis", "yAxis")

    override def finishSerialization(base: WorkbookElementSerializable, e: CoordinatePlotInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("title", e.title).withElementAddedAs("xLabel", e.xLabel).withElementAddedAs("yLabel", e.yLabel)
        .withElementAddedAs("xAxis", e.xAxis).withElementAddedAs("yAxis", e.yAxis)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, CoordinatePlotInteraction] =
      for {
        title <- e.getElementAs[LanguageMapContentId]("title")
        xLabel <- e.getElementAs[LanguageMapContentId]("xLabel")
        yLabel <- e.getElementAs[LanguageMapContentId]("yLabel")
        xAxis <- e.getElementAs[PlotAxis]("xAxis")
        yAxis <- e.getElementAs[PlotAxis]("yAxis")
      } yield CoordinatePlotInteraction(e.elementId, title, xLabel, yLabel, xAxis, yAxis)
  }
}
