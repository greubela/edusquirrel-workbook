package it.evadid.homepage.webElements.editor.evacuation.grid.control

import it.evadid.homepage.webElements.editor.evacuation.control.EvaControlMode
import it.evadid.evacuation.core.datastructures.matrix.PositionInMatrix
import it.evadid.evacuation.core.graphic.sprites.traits.OverlaySprite
import it.evadid.evacuation.evacuationGrid.configuration.ui.PersonDrawingInformation
import it.evadid.homepage.webElements.editor.evacuation.grid.control.traits.TileMapController

trait EvacuationGridControlMode extends EvaControlMode {

  def mainAreaTileMapController: TileMapController

  def getOverlays(): List[(PositionInMatrix, OverlaySprite)]

  def getDrawingInformation(): Map[Int, PersonDrawingInformation] = Map()

}
