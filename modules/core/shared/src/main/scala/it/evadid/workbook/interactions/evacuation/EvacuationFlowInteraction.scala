package it.evadid.workbook.interactions.evacuation

import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphModel
import it.evadid.workbook.abstractions.InteractionFormat.EvacuationFlowInteractionFormat
import it.evadid.workbook.abstractions.WorkbookInteractionElement
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

/** evacuationFlow's graph scenario: routers holding people, exits and the connections between them. The answer is the scenario;
  * simulating it is the player's concern and is not saved. */
case class EvacuationFlowInteraction(elementId: String, initial: EvaGraphModel = EvacuationFlowInteraction.sportsHall)
    extends WorkbookInteractionElement[EvacuationFlowInteractionFormat.type] {

  EvacuationFlowInteraction.validate(initial)

  override val defaultValue = initial
  override lazy val childrenOfThisElement = Nil

  override val associatedFactory = EvacuationFlowInteraction.factory

  override def validateState(value: EvaGraphModel): Unit = EvacuationFlowInteraction.validate(value)

}

object EvacuationFlowInteraction {

  /** The drawing area in canvas pixels: editor, player and preview show the same area. */
  val width = 800
  val height = 560
  val maxRouters = 80
  val maxPeoplePerRouter = 99
  val maxParallelism = 20
  val maxDelayInMs = 30000

  /** evacuationFlow's example graphs, by their label's text key. */
  def sportsHall: EvaGraphModel = EvaGraphModel.createSportsHall()

  val presets: Seq[(String, EvaGraphModel)] = List(
    "evacuationFlowPresetSportsHall" -> sportsHall,
    "evacuationFlowPresetCorridor" -> EvaGraphModel.createQuickTest())

  /** Whether `graph` is a scenario the editor can show and the player can simulate. */
  def isValid(graph: EvaGraphModel): Boolean =
    graph.nodesList.size <= maxRouters && graph.nodesList.distinct.size == graph.nodesList.size &&
      graph.nodesList.forall(router => router.pos.x >= 0 && router.pos.x <= width && router.pos.y >= 0 && router.pos.y <= height &&
        router.initCapacity >= 0 && router.initCapacity <= maxPeoplePerRouter) &&
      graph.edgesList.forall(edge => graph.nodesList.contains(edge.start) && graph.nodesList.contains(edge.dest) && edge.start != edge.dest &&
        edge.content.maxParallelism <= maxParallelism && edge.content.delayInMs > 0 && edge.content.delayInMs <= maxDelayInMs)

  def validate(graph: EvaGraphModel): Unit =
    require(isValid(graph), s"An evacuation graph has at most $maxRouters distinct routers inside ${width}×$height, at most " +
      s"$maxPeoplePerRouter people per router, and connections between two of its routers with a width of at most $maxParallelism " +
      s"and a positive delay of at most $maxDelayInMs ms")

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[EvacuationFlowInteraction] {
    override protected val constructorFieldOrder = List("elementId", "initial")

    override def finishSerialization(base: WorkbookElementSerializable, e: EvacuationFlowInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("initial", e.initial)

    override def finishDeserialization(e: WorkbookElementSerializable): EvacuationFlowInteraction =
      EvacuationFlowInteraction(e.elementId, e.getElementAs[EvaGraphModel]("initial"))
  }

}
