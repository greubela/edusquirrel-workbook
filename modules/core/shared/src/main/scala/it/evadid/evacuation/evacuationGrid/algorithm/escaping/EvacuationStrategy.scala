package it.evadid.evacuation.evacuationGrid.algorithm.escaping

import it.evadid.evacuation.core.datastructures.matrix.{Neighbourhood, PositionInMatrix}
import it.evadid.evacuation.evacuationGrid.model.{EvaFloorMap, Person}


trait EvacuationStrategy[I, J] {

  /** What the strategy needs throughout a simulation, such as its ways to the exits ([[RoutingMap]]). */
  def createInitialSimulationInformation(initialState: EvaFloorMap, neighbourhood: Neighbourhood): I

  def createInitialStepInformation(initialState: EvaFloorMap, neighbourhood: Neighbourhood, stepInformation: I): J

  def calculateNextMicroStep(currentState: EvaFloorMap, neighbourhood: Neighbourhood, blockedPositions: collection.Set[PositionInMatrix], simInfo: I, stepInfo: J, alreadyMoved: collection.Set[Person], notMovedYet: collection.Set[Person]): Option[PersonRoutingOption[PositionInMatrix]] = {

    var notMovedOrdered = getPersonOrderSelector.setOrderOfMicroMovement(currentState, notMovedYet.toSeq)
    var desiredMovement: Option[PersonRoutingOption[PositionInMatrix]] = None
    while (desiredMovement.isEmpty && notMovedOrdered.nonEmpty) {
      val nextToTry = notMovedOrdered.head
      notMovedOrdered = notMovedOrdered.tail

      desiredMovement = tryToRoute(nextToTry, currentState, blockedPositions, neighbourhood, simInfo, stepInfo)
    }
    desiredMovement
  }

  def tryToRoute(person: Person, currentState: EvaFloorMap, blockedPositions: collection.Set[PositionInMatrix], neighbourhood: Neighbourhood, simInfo: I, stepInfo: J): Option[PersonRoutingOption[PositionInMatrix]]

  def getPersonOrderSelector: PersonOrderSelector[I, J]

}

