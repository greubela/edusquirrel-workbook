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

/** Construction criteria only; they do not certify reachability or evacuation safety. */
case class EvacuationFloorRequirements(minPeople: Int = 1, minExits: Int = 1) derives ReadWriter {
  require(minPeople >= 0 && minExits >= 0, "Minimum counts must be non-negative")

  def isSatisfiedBy(floor: EvacuationFloorPlan): Boolean =
    floor.peopleCount >= minPeople && floor.exitCount >= minExits
}

case class EvacuationConstructFloorInteraction(elementId: ElementId,
    initial: EvacuationFloorPlan = EvacuationFloorPlan.empty(),
    requirements: EvacuationFloorRequirements = EvacuationFloorRequirements())
  extends WorkbookInteractionElement[EvacuationConstructFloorInteractionFormat.type] {

  override val defaultValue = initial
  override lazy val childrenOfThisElement = Nil

  override val associatedFactory = EvacuationConstructFloorInteraction.factory

  def isPassed(answer: InteractionStateType): Boolean = requirements.isSatisfiedBy(answer)

}

object EvacuationConstructFloorInteraction {

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[EvacuationConstructFloorInteraction] {
    override protected val constructorFieldOrder = List("elementId", "initial", "requirements")

    override def finishSerialization(base: WorkbookElementSerializable, e: EvacuationConstructFloorInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("initial", e.initial).withElementAddedAs("requirements", e.requirements)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, EvacuationConstructFloorInteraction] =
      for {
        initial <- e.getElementAs[EvacuationFloorPlan]("initial")
        requirements <- e.getElementAs[EvacuationFloorRequirements]("requirements")
      } yield EvacuationConstructFloorInteraction(e.elementId, initial, requirements)
  }
}
