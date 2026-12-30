package it.evadid.homepage.webElements.editor.evacuation.grid.control

import it.evadid.evacuation.core.datastructures.matrix.PositionInMatrix
import it.evadid.evacuation.core.graphic.sprites.traits.OverlaySprite
import it.evadid.evacuation.evacuationGrid.configuration.ui.PersonDrawingInformation
import it.evadid.homepage.webElements.editor.evacuation.grid.control.traits.TileMapController

/** What a click or hover on the floor does, and what it overlays; a mode is entered and left as its editor shows it. */
trait EvacuationGridControlMode {

  def onEnteringMode(): Unit

  def onLeavingMode(): Unit

  def mainAreaTileMapController: TileMapController

  def getOverlays(): List[(PositionInMatrix, OverlaySprite)]

  def getDrawingInformation(): Map[Int, PersonDrawingInformation] = Map()

}
