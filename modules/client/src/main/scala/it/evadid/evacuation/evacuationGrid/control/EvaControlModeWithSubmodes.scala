package it.evadid.evacuation.evacuationGrid.control

import it.evadid.evacuation.control.EvaControlMode
import it.evadid.evacuation.core.datastructures.matrix.PositionInMatrix
import it.evadid.evacuation.core.graphic.sprites.traits.OverlaySprite
import it.evadid.evacuation.evacuationGrid.control.traits.TileMapController

abstract class EvaControlModeWithSubmodes extends EvacuationGridControlMode {

  var currentMode: EvacuationGridControlMode = controlModes.head

  def switchMode(newMode: EvacuationGridControlMode): Unit = {

  }

  override def onEnteringMode(): Unit = {
    controlModes.foreach(_.onEnteringMode())
  }

  override def onLeavingMode(): Unit = {
    controlModes.foreach(_.onLeavingMode())
  }

  override def getOverlays(): List[(PositionInMatrix, OverlaySprite)] = {
    currentMode.getOverlays()
  }

  override def mainAreaTileMapController: TileMapController = ???


  val controlModes: List[EvacuationGridControlMode]


}
