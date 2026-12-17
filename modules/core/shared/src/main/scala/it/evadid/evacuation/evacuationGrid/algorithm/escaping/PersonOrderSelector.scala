package it.evadid.evacuation.evacuationGrid.algorithm.escaping

import it.evadid.evacuation.evacuationGrid.model.*
import it.evadid.evacuation.evacuationGrid.model.{EvaFloorMap, Person}

import scala.util.Random

trait PersonOrderSelector[I, J] {

  def setOrderOfMicroMovement(currentState: EvaFloorMap, notMovedYet: Seq[Person]): Seq[Person]
}

object PersonOrderSelector {

  def getIdSelector[I, J]: PersonOrderSelector[I, J] = new PersonOrderSelector[I, J] {
    override def setOrderOfMicroMovement(currentState: EvaFloorMap, notMovedYet: Seq[Person]): Seq[Person] = notMovedYet.sortBy(_.id)
  }

  private val universalRandom = new Random()

  def getRandomSelector[I, J]: PersonOrderSelector[I, J] = new PersonOrderSelector[I, J] {
    override def setOrderOfMicroMovement(currentState: EvaFloorMap, notMovedYet: Seq[Person]): Seq[Person] =
      universalRandom.shuffle(notMovedYet)
  }

  def getAirlineSelector[I, J]: PersonOrderSelector[I, J] = new PersonOrderSelector[I, J] {
    override def setOrderOfMicroMovement(currentState: EvaFloorMap, notMovedYet: Seq[Person]): Seq[Person] = {
      val floorMatrix = new FloorMatrix(currentState.floorMatrix)

      val airlineOrdering: Ordering[Person] = Ordering.by(person => {
        floorMatrix.savePositions.map(_.cPos.euclidianDistTo(person.pos)).min
      })

      notMovedYet.sorted(using airlineOrdering)

    }
  }


}