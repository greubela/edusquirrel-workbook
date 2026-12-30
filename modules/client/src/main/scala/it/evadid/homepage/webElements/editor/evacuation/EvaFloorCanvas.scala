package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.evacuation.core.datastructures.matrix.PositionInMatrix
import it.evadid.evacuation.core.graphic.model.EvaImage
import it.evadid.evacuation.core.graphic.spritemap.{EvaSpriteMap, SpriteMapResourceIdentifier}
import it.evadid.evacuation.core.graphic.sprites.BasicOverlaySprite
import it.evadid.evacuation.core.graphic.sprites.traits.{OverlaySprite, Sprite}
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.evacuation.grid.control.floorMaps.ControllableCanvasFloorMap
import it.evadid.homepage.webElements.editor.evacuation.grid.control.traits.TileMapController
import it.evadid.evacuation.evacuationGrid.model.EvaFloorMap
import it.evadid.homepage.webElements.editor.evacuation.html.elements.ImageDrawer
import org.scalajs.dom

import scala.concurrent.ExecutionContext.Implicits.global

/** evacuationGrid's main area: its canvas floor map draws `floor` with `overlays`, in the sprite map of the floor's `layout`
  * that the user's configuration chooses, else in the one fitting the area's width ([[SpriteMapResourceIdentifier.fitting]]);
  * recreated when the floor's dimension or that sprite map changes. The sprite maps of a layout share their tiles, so any
  * of them draws the floor.
  */
object EvaFloorCanvas {

  /** Every frame the floor can show, so that the first complete redraw follows their loading. */
  private def frames(spriteMap: EvaSpriteMap): Seq[EvaImage] =
    (spriteMap.sprites.map(_.frameData) :+ BasicOverlaySprite.whiteOverlay.frameData).distinct
      .map(frame => EvaImage.fromPath(spriteMap.getFullSpritePath(frame)))

  /** The width inside `area`'s padding, whenever it changes; the area keeps room for its scrollbar (`scrollbar-gutter`), so a
    * scrollbar that a sprite map brings does not change the width that chose it. */
  private def observeWidth(area: dom.html.Element, width: Var[Option[Double]], owner: Owner): Unit = {
    def update(): Unit = {
      val style = dom.window.getComputedStyle(area)
      def pixels(length: String): Double = length.stripSuffix("px").toDoubleOption.getOrElse(0d)
      width.set(Some(area.clientWidth - pixels(style.paddingLeft) - pixels(style.paddingRight)))
    }
    val observer = new dom.ResizeObserver((_, _) => update())
    observer.observe(area)
    new Subscription(owner, () => observer.disconnect())
    update()
  }

  def apply(fullInfo: FullInfo, layout: String, floor: StrictSignal[EvaFloorMap], overlays: Signal[List[(PositionInMatrix, OverlaySprite)]],
      controller: TileMapController): HtmlElement = {
    val width = Var(Option.empty[Double])
    val chosen = fullInfo.homepage.evacuationConfig.signal.map(_.spriteMapOf(layout)).distinct
    val shown = floor.map(_.floorMatrix.dim).distinct.combineWith(width.signal, chosen).map((dim, available, choice) =>
      available.flatMap(within => choice.orElse(SpriteMapResourceIdentifier.fitting(layout, dim.cols, within))).map(dim -> _)).distinct
    div(cls := "eva-main",
      onMountCallback(context => observeWidth(context.thisNode.ref, width, context.owner)),
      child.maybe <-- shown.map(_.map((dim, id) => {
        val spriteMap = ScenarioEditor.spriteMap(fullInfo, id)
        val imagesReady = Var(false)
        val floorMap = ControllableCanvasFloorMap(spriteMap, () => floor.now().floorMatrix.mapTiles(tile => tile: Sprite), controller,
          () => false, () => 0L)
        foreignHtmlElement(floorMap.floorMapElement.asInstanceOf[dom.html.Canvas]).amend(
          styleAttr := s"--eva-cols: ${dim.cols}; --eva-rows: ${dim.rows}; --eva-tile-size: ${spriteMap.spriteSize}px",
          onMountCallback(_ => ImageDrawer.preload(frames(spriteMap)).foreach(_ => imagesReady.set(true))),
          floor.combineWith(overlays, imagesReady.signal) --> ((current, shown, _) =>
            floorMap.redraw(shown.filter(_._1.isInRange), current.persons, Map())))
      })))
  }

}
