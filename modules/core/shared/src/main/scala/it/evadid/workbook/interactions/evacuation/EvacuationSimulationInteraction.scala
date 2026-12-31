package it.evadid.workbook.interactions.evacuation

import it.evadid.core.util.error.SerializedException

import it.evadid.core.util.io.Serializer
import it.evadid.core.util.io.serializer.{DefaultSerializer}
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement, *}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import it.evadid.workbook.history.InteractionHistory
import upickle.default.*

import it.evadid.workbook.abstractions.*
import it.evadid.workbook.abstractions.InteractionFormat.*

/** Saves the editable scenario/settings and explicitly recorded runs, not transient playback; the run of the current
  * floor is an annotation ([[EvacuationGridAnnotator]]).
  */
case class EvacuationSimulationInteraction(elementId: ElementId, initial: EvacuationExperiment = EvacuationExperiment.initial)
  extends WorkbookInteractionElement[EvacuationExperimentFormat.type] {

  override val defaultValue = initial
  override lazy val childrenOfThisElement = Nil
  override val annotationElements = List(EvacuationGridAnnotator())

  override val associatedFactory = EvacuationSimulationInteraction.factory

}

object EvacuationSimulationInteraction {

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[EvacuationSimulationInteraction] {
    override protected val constructorFieldOrder = List("elementId", "initial")

    override def finishSerialization(base: WorkbookElementSerializable, e: EvacuationSimulationInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("initial", e.initial)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, EvacuationSimulationInteraction] =
      for {
        initial <- e.getElementAs[EvacuationExperiment]("initial")
      } yield EvacuationSimulationInteraction(e.elementId, initial)
  }
}
