package it.evadid.evacuation.evacuationGrid.configuration.ui

import it.evadid.evacuation.core.datastructures.matrix.Direction

case class PersonDrawingInformation(directionToMove: Direction, doesMoveInCurrentStep: Boolean, toMoveInStep: Boolean)
