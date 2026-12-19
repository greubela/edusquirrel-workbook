package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.evacuation.core.datastructures.matrix.PositionInMatrix
import it.evadid.evacuation.core.graphic.model.EvaImage
import it.evadid.evacuation.core.graphic.spritemap.EvaSpriteMap
import it.evadid.evacuation.core.graphic.sprites.BasicOverlaySprite
import it.evadid.evacuation.core.graphic.sprites.traits.{OverlaySprite, Sprite}
import it.evadid.homepage.webElements.editor.evacuation.grid.control.floorMaps.ControllableCanvasFloorMap
import it.evadid.homepage.webElements.editor.evacuation.grid.control.traits.TileMapController
import it.evadid.evacuation.evacuationGrid.model.EvaFloorMap
import it.evadid.homepage.webElements.editor.evacuation.html.elements.ImageDrawer
import org.scalajs.dom

import scala.concurrent.ExecutionContext.Implicits.global

/** evacuationGrid's main area: its canvas floor map draws `floor` with `overlays`; recreated when the floor's dimension changes. */
object EvaFloorCanvas {

  /** Every frame the floor can show, so that the first complete redraw follows their loading. */
  private def frames(spriteMap: EvaSpriteMap): Seq[EvaImage] =
    (spriteMap.sprites.map(_.frameData) :+ BasicOverlaySprite.whiteOverlay.frameData).distinct
      .map(frame => EvaImage.fromPath(spriteMap.getFullSpritePath(frame)))

  def apply(spriteMap: EvaSpriteMap, floor: StrictSignal[EvaFloorMap], overlays: Signal[List[(PositionInMatrix, OverlaySprite)]],
      controller: TileMapController): HtmlElement = {
    val imagesReady = Var(false)
    div(cls := "eva-main",
      onMountCallback(_ => ImageDrawer.preload(frames(spriteMap)).foreach(_ => imagesReady.set(true))),
      child <-- floor.map(_.floorMatrix.dim).distinct.map(dim => {
        val floorMap = ControllableCanvasFloorMap(spriteMap, () => floor.now().floorMatrix.mapTiles(tile => tile: Sprite), controller,
          () => false, () => 0L)
        foreignHtmlElement(floorMap.floorMapElement.asInstanceOf[dom.html.Canvas]).amend(
          styleAttr := s"--eva-cols: ${dim.cols}; --eva-rows: ${dim.rows}; --eva-tile-size: ${spriteMap.spriteSize}px",
          floor.combineWith(overlays, imagesReady.signal) --> ((current, shown, _) =>
            floorMap.redraw(shown.filter(_._1.isInRange), current.persons, Map())))
      }))
  }

}
