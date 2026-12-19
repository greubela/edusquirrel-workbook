package it.evadid.homepage.webElements.editor.evacuation.grid.control.floorMaps

import it.evadid.evacuation.core.datastructures.matrix.PositionInMatrix
import it.evadid.evacuation.core.graphic.sprites.traits.{OverlaySprite, Sprite}
import it.evadid.evacuation.evacuationGrid.configuration.ui.PersonDrawingInformation
import it.evadid.homepage.webElements.editor.evacuation.grid.control.traits.TileMapController
import it.evadid.evacuation.evacuationGrid.model.Person
import org.scalajs.dom.Element

trait FloorMap {


  def tileMapController: TileMapController

  def floorMapElement: Element

  def redraw(overlaySprites: List[(PositionInMatrix, OverlaySprite)], persons: Set[Person], personInformation: Map[Int, PersonDrawingInformation]): Unit


}

object FloorMap {

  private case class TileDrawingInfo(sprite: Sprite, pim: PositionInMatrix, overlays: List[Sprite])

}