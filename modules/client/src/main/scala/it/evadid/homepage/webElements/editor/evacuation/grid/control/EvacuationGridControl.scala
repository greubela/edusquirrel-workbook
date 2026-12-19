package it.evadid.homepage.webElements.editor.evacuation.grid.control

import it.evadid.homepage.webElements.editor.evacuation.control.EvaControl
import it.evadid.evacuation.core.datastructures.matrix.PositionInMatrix
import it.evadid.evacuation.core.graphic.spritemap.SpriteMapResourceIdentifier
import it.evadid.evacuation.core.graphic.sprites.traits.{OverlaySprite, Sprite}
import it.evadid.homepage.webElements.editor.evacuation.grid.io.utility.BufferedExecution
import it.evadid.homepage.webElements.editor.evacuation.grid.control.floorMaps.{ControllableCanvasFloorMap, FloorMap}
import it.evadid.homepage.webElements.editor.evacuation.grid.control.traits.TileMapController
import it.evadid.homepage.webElements.editor.evacuation.grid.model.ProgramState
import it.evadid.homepage.webElements.editor.evacuation.html.HtmlHelper
import org.scalajs.dom.{Element, document, window}

object EvacuationGridControl extends EvaControl[EvacuationGridControlMode] {


  private var ctrlFloorMap: FloorMap = null
  val redrawingBuffer: BufferedExecution = new BufferedExecution(() => redrawTiles(), 100, 10)

  def adjustSpriteSize(): Unit = {

    val sameSpritemaps = SpriteMapResourceIdentifier.availableSpriteMaps.filter(id => id.layout == ProgramState.instance.spriteMap.now().id.layout)
    val dest: Option[SpriteMapResourceIdentifier] = sameSpritemaps.filter(_.size * ProgramState.instance.floorMap.now().floorMatrix.dim.cols < window.innerWidth * 0.7).filter(_.size * ProgramState.instance.floorMap.now().floorMatrix.dim.rows < window.innerHeight * 0.8).maxByOption(_.size)

    if (dest.isDefined && dest.get != ProgramState.instance.spriteMap.now().id) {
      ProgramState.instance.cache.loadSpriteMap(dest.get)
      /*val newSpriteOp = SpriteMapResourceLoader.loadWithSize(ProgramState.instance.spriteMap.now(), destSize.get)
      newSpriteOp.foreach(_.foreach(newSpriteMap => ProgramState.instance.spriteMap.set(newSpriteMap)))*/
    }

  }


  def requestRedrawTiles(): Unit = {
    redrawingBuffer.requestExecution()
  }

  private def redrawTiles(): Unit = {

    val timeStart = System.currentTimeMillis()
    if (ctrlFloorMap == null) {
      // assert(ctrlFloorMap != null, "Error: Called ctrlFloorMap before initialization!!")
      redrawMainArea()
    } else {
      //  val overlaysPersons = ProgramState.instance.floorMap.now().persons.map(person => (person.pos, person.sprite)).toList
      val overlaysControl = controlMode.getOverlays().filter(_._1.isInRange)

      ctrlFloorMap.redraw(overlaysControl, ProgramState.instance.floorMap.now().persons, controlMode.getDrawingInformation())

    }
    val diff = (System.currentTimeMillis() - timeStart) / 1000.0
    println("[EvacuationGridControl::redrawTiles()] finished drawing in " + diff + "s!")

  }

  def redrawMainArea(): Unit = {

    //ctrlFloorMap = new ControllableHtmlFloorMap(ProgramState.instance.spriteMap.now(), ProgramState.instance.floorMap.now().floorMatrix.mapTiles(_.asInstanceOf[Sprite]), controlMode.mainAreaTileMapController)

    redrawTiles()
  }

  override def getNoopMode(): EvacuationGridControlMode = new EvacuationGridControlMode {
    override def mainAreaTileMapController: TileMapController = TileMapController.noopController

    override def onEnteringMode(): Unit = {}

    override def onLeavingMode(): Unit = {}

    override def getOverlays(): List[(PositionInMatrix, OverlaySprite)] = List()

    override def getControlElement: Element = document.createElement("div")
  }

  override def reloadMainArea(): Unit = {
    HtmlHelper.clearChildrenFromId("eva-main")

    ctrlFloorMap = new ControllableCanvasFloorMap(ProgramState.instance.spriteMap.now(),
      () => ProgramState.instance.floorMap.now().floorMatrix.mapTiles(_.asInstanceOf[Sprite]), controlMode.mainAreaTileMapController,
      () => ProgramState.instance.config.showAnimations.value, () => ProgramState.instance.graphicConfig.animationCounter.now())
    val mainDiv: Element = document.getElementById("eva-main")
    mainDiv.appendChild(ctrlFloorMap.floorMapElement)

    redrawMainArea()
  }
}
