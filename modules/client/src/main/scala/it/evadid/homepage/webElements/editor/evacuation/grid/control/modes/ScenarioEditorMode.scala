package it.evadid.homepage.webElements.editor.evacuation.grid.control.modes

import it.evadid.evacuation.core.datastructures.matrix.{Matrix, PositionInMatrix}
import it.evadid.evacuation.core.graphic.sprites.BasicOverlaySprite
import it.evadid.evacuation.core.graphic.sprites.traits.{FloorSprite, OverlaySprite, PersonSprite, Sprite}
import it.evadid.homepage.webElements.editor.evacuation.grid.control._
import it.evadid.evacuation.evacuationGrid.control.traits.SimpleTileMapController
import it.evadid.homepage.webElements.editor.evacuation.grid.control.traits.TileMapController
import it.evadid.homepage.webElements.editor.evacuation.grid.graphic.ImageConfigFactory
import it.evadid.evacuation.evacuationGrid.model
import it.evadid.evacuation.core.graphic.spritemap.EvaSpriteMap
import it.evadid.evacuation.evacuationGrid.model.EvaFloorMap
import org.scalajs.dom.{Element, document}

/** State injection lets workbook editors reuse the evacuationGrid controls without changing the live simulator. */
case class ScenarioEditorMode(
    readFloor: () => EvaFloorMap,
    writeFloor: EvaFloorMap => Unit,
    readSprites: () => EvaSpriteMap,
    redraw: () => Unit,
    canEdit: () => Boolean = () => true,
    maxDimension: Option[Int] = None) extends EvacuationGridControlMode {

  private def spriteMap = readSprites()

  private def floorMatrix = readFloor().floorMatrix

  private def persons = readFloor().persons

  def selectSprite(sprite: Sprite): Unit = selectedTile = Some(sprite)


  private var overlays: List[(PositionInMatrix, OverlaySprite)] = List()

  override def onEnteringMode(): Unit = {}

  override def onLeavingMode(): Unit = {
    overlays = List()
    selectedTile = Option.empty
  }

  override def getOverlays(): List[(PositionInMatrix, OverlaySprite)] = {
    overlays.toList
  }

  /** The controls enlarging (left) and shrinking (right) the floor towards a direction. */
  def resizeControls: Element = {
    val tileSize = spriteMap.spriteSize
    val tile = document.createElement("div")
    tile.setAttribute("id", "map-editor-control")
    tile.appendChild(createAddControl(tileSize))
    tile.appendChild(createRemoveControl(tileSize))
    tile
  }

  private var selectedTile: Option[Sprite] = Option.empty

  def mainAreaTileMapController: TileMapController = TileMapController.from(new SimpleTileMapController {

    override def onOver(pos: PositionInMatrix): Unit = {
      overlays = if (selectedTile.isEmpty) List((pos, BasicOverlaySprite.whiteOverlay))
      else List((pos, BasicOverlaySprite.whiteOverlay), (pos, OverlaySprite.fromSprite(selectedTile.get)))
      redraw()
    }

    override def onClick(pos: PositionInMatrix): Unit = if (canEdit() && pos.isInRange && pos.dim == floorMatrix.dim) selectedTile match {
      case None => ()
      case Some(sprite: FloorSprite) =>
        val newState = EvaFloorMap(floorMatrix.replace(pos, sprite), persons)
        writeFloor(newState)
      case Some(sprite: PersonSprite) => {
        personAddedRequest(pos, sprite)
      }
      case Some(sprite: Sprite) => throw new UnsupportedOperationException("Cannot handly sprite type " + sprite.getClass + " in ScenarioEditorMode Clicking!")

    }

    override def onLeaving(): Unit = {
      overlays = List()
      redraw()
    }

    override def onDragAndDrop(startTile: PositionInMatrix, endTile: PositionInMatrix, draggedOver: Set[PositionInMatrix]): Unit = {

    }
  })

  private def personAddedRequest(pos: PositionInMatrix, sprite: PersonSprite): Unit = {
    val existingAtPos = persons.find(_.pos == pos)
    // Same sprite to existing location: Remove
    val newState =
      if (existingAtPos.nonEmpty && existingAtPos.get.sprite == sprite) {
        model.EvaFloorMap(floorMatrix, persons.filter(_.pos != pos))
      }
      // Different sprite or existing location: Replace // Add new
      else {
        readFloor().insertOrSetPersonAtPosition(pos, sprite)
      }

    writeFloor(newState)
  }

  def handleExtend(top: Boolean, left: Boolean, bottom: Boolean, right: Boolean): Unit = {
    val dim = floorMatrix.dim
    val fits = maxDimension.forall(limit => dim.cols + (if (left) 1 else 0) + (if (right) 1 else 0) <= limit &&
      dim.rows + (if (top) 1 else 0) + (if (bottom) 1 else 0) <= limit)
    if (canEdit() && fits) writeFloor(readFloor().extendMatrix(top, left, bottom, right, spriteMap.defaultEmpty))
  }

  def handleShrink(top: Boolean, left: Boolean, bottom: Boolean, right: Boolean): Unit = {
    if (canEdit()) writeFloor(readFloor().shrinkMatrix(top, left, bottom, right))
  }


  private def createAddControl(tileSize: Int): Element = {

    val control = document.createElement("div")
    control.setAttribute("id", "map-editor-control-a")
    control.setAttribute("class", "inner-map-editor-control")

    val addControl = control

    addControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionTL", "ArrowTL", _ => handleExtend(true, true, false, false)).createImage())
    addControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionT", "ArrowT", _ => handleExtend(true, false, false, false)).createImage())
    addControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionTR", "ArrowTR", _ => handleExtend(true, false, false, true)).createImage())

    addControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionL", "ArrowL", _ => handleExtend(false, true, false, false)).createImage())
    addControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionEP", "Plus", _ => handleExtend(true, true, true, true)).createImage())
    addControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionR", "ArrowR", _ => handleExtend(false, false, false, true)).createImage())

    addControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionBL", "ArrowBL", e => handleExtend(false, true, true, false)).createImage())
    addControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionB", "ArrowB", e => handleExtend(false, false, true, false)).createImage())
    addControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionBR", "ArrowBR", e => handleExtend(false, false, true, true)).createImage())

    addControl
  }

  private def createRemoveControl(tileSize: Int): Element = {


    val control = document.createElement("div")
    control.setAttribute("id", "map-editor-control-b")
    control.setAttribute("class", "inner-map-editor-control")

    val remControl = control

    remControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionTL", "ArrowBR", e => handleShrink(true, true, false, false)).createImage())
    remControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionB", "ArrowB", e => handleShrink(true, false, false, false)).createImage())
    remControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionTR", "ArrowBL", e => handleShrink(true, false, false, true)).createImage())

    remControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionL", "ArrowR", e => handleShrink(false, true, false, false)).createImage())
    remControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionEM", "Minus", e => handleShrink(true, true, true, true)).createImage())
    remControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionR", "ArrowL", e => handleShrink(false, false, false, true)).createImage())

    remControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionBL", "ArrowTR", e => handleShrink(false, true, true, false)).createImage())
    remControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionB", "ArrowT", e => handleShrink(false, false, true, false)).createImage())
    remControl.appendChild(ImageConfigFactory.forExtensionButton(spriteMap.resourceRoot, "ExtensionBR", "ArrowTL", e => handleShrink(false, false, true, true)).createImage())

    remControl
  }

}
