package it.evadid.workbook.interactions.evacuation

import it.evadid.core.util.error.SerializedException

import it.evadid.evacuation.core.io.instances.eva.evacuationFlow.{EvaFlowGraphBase64Converter, EvaGraphFlowJsonConverter}
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphModel
import it.evadid.workbook.abstractions.InteractionFormat.EvacuationFlowInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

import scala.util.Try

/** A flow evacuation scenario ([[EvacuationFlowScenario]]): routers holding people, exits and the connections between
  * them, drawn on an area of its own size, possibly over a background image. The answer is the scenario; each
  * simulation of it is an annotation per strategy ([[EvacuationFlowAnnotator]]).
  */
case class EvacuationFlowInteraction(elementId: ElementId, initial: EvacuationFlowScenario = EvacuationFlowInteraction.sportsHall)
  extends WorkbookInteractionElement[EvacuationFlowInteractionFormat.type] {

  EvacuationFlowInteraction.validate(initial)

  override val defaultValue = initial
  override lazy val childrenOfThisElement = Nil
  override val annotationElements = List(EvacuationFlowAnnotator())

  override val associatedFactory = EvacuationFlowInteraction.factory

  override def validateState(value: EvacuationFlowScenario): Unit = EvacuationFlowInteraction.validate(value)

}

object EvacuationFlowInteraction {

  val maxRouters = 80
  val maxPeoplePerRouter = 99
  val maxParallelism = 20
  val maxDelayInMs = 30000

  /** The original application's example graphs, by their label's text key. */
  def sportsHall: EvacuationFlowScenario = EvacuationFlowScenario(EvaGraphModel.createSportsHall())

  val presets: Seq[(String, EvacuationFlowScenario)] = List(
    "evacuationFlowPresetSportsHall" -> sportsHall,
    "evacuationFlowPresetCorridor" -> EvacuationFlowScenario(EvaGraphModel.createQuickTest()))

  /** Whether `scenario` is one the editor can show and the player can simulate. */
  def isValid(scenario: EvacuationFlowScenario): Boolean = {
    import scenario.{graph, width, height}
    width >= EvacuationFlowScenario.minSize && width <= EvacuationFlowScenario.maxWidth &&
      height >= EvacuationFlowScenario.minSize && height <= EvacuationFlowScenario.maxHeight &&
      scenario.background.forall(EvacuationFlowBackground.isValid) &&
      graph.nodesList.size <= maxRouters && graph.nodesList.distinct.size == graph.nodesList.size &&
      graph.nodesList.forall(router => router.pos.x >= 0 && router.pos.x <= width && router.pos.y >= 0 && router.pos.y <= height &&
        router.initCapacity >= 0 && router.initCapacity <= maxPeoplePerRouter) &&
      graph.edgesList.forall(edge => graph.nodesList.contains(edge.start) && graph.nodesList.contains(edge.dest) && edge.start != edge.dest &&
        edge.content.maxParallelism <= maxParallelism && edge.content.delayInMs > 0 && edge.content.delayInMs <= maxDelayInMs)
  }

  def validate(scenario: EvacuationFlowScenario): Unit =
    require(isValid(scenario), s"An evacuation flow scenario is between ${EvacuationFlowScenario.minSize} and " +
      s"${EvacuationFlowScenario.maxWidth}×${EvacuationFlowScenario.maxHeight} pixels, has at most $maxRouters distinct routers inside " +
      s"it, at most $maxPeoplePerRouter people per router, connections between two of its routers with a width of at most " +
      s"$maxParallelism and a positive delay of at most $maxDelayInMs ms, and at most a small background image")

  /** The graph a text written by the original application's Store holds, as JSON or Base64; why it holds none. */
  def readGraph(text: String): Either[String, EvaGraphModel] = {
    val trimmed = text.trim
    Try(EvaGraphFlowJsonConverter.decode(trimmed)).orElse(Try(EvaFlowGraphBase64Converter.decode(trimmed))).toEither
      .left.map(_ => "The text is neither a scenario in JSON nor in Base64")
  }

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[EvacuationFlowInteraction] {
    override protected val constructorFieldOrder = List("elementId", "initial")

    override def finishSerialization(base: WorkbookElementSerializable, e: EvacuationFlowInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("initial", e.initial)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, EvacuationFlowInteraction] =
      for {
        initial <- e.getElementAs[EvacuationFlowScenario]("initial")
      } yield EvacuationFlowInteraction(e.elementId, initial)
  }

}
