package it.evadid.homepage.webElements.editor.evacuation.grid.control.floorMaps

import it.evadid.evacuation.core.datastructures.matrix.PositionInMatrix
import it.evadid.evacuation.core.graphic.sprites.traits.OverlaySprite
import it.evadid.homepage.webElements.editor.evacuation.grid.control.traits.TileMapController
import it.evadid.evacuation.evacuationGrid.model.Person
import org.scalajs.dom.Element

trait FloorMap {
  def tileMapController: TileMapController

  def floorMapElement: Element

  def redraw(overlaySprites: List[(PositionInMatrix, OverlaySprite)], persons: Set[Person]): Unit
}
