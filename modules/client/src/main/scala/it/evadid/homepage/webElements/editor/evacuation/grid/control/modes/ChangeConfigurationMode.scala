package it.evadid.homepage.webElements.editor.evacuation.grid.control.modes

import it.evadid.evacuation.core.datastructures.matrix.PositionInMatrix
import it.evadid.evacuation.core.graphic.spritemap.SpriteMapResourceIdentifier
import it.evadid.evacuation.core.graphic.sprites.traits.OverlaySprite
import it.evadid.homepage.webElements.editor.evacuation.grid.control.EvacuationGridControlMode
import it.evadid.homepage.webElements.editor.evacuation.grid.control.traits.TileMapController
import it.evadid.homepage.webElements.editor.evacuation.grid.model.ProgramState
import it.evadid.homepage.webElements.editor.evacuation.html.EvaHtmlFactory
import org.scalajs.dom.{Element, document}

import scala.concurrent.{ExecutionContext, ExecutionContextExecutor}

case class ChangeConfigurationMode() extends EvacuationGridControlMode {

  private implicit val context: ExecutionContextExecutor = ExecutionContext.global

  override def onEnteringMode(): Unit = {}

  override def onLeavingMode(): Unit = {}

  override def getOverlays(): List[(PositionInMatrix, OverlaySprite)] = List()

  override def getControlElement: Element = {

    val control = document.createElement("div")
    control.setAttribute("id", "configuration-control")

    control.appendChild(EvaHtmlFactory.createRadioButtonForm(ProgramState.instance.config.neighbourhood))
    control.appendChild(EvaHtmlFactory.createRadioButtonForm(ProgramState.instance.config.strategy))

    control.appendChild(EvaHtmlFactory.createPropertyTickBox(ProgramState.instance.config.showAnimations))

    val func: SpriteMapResourceIdentifier => Boolean = _.layout == ProgramState.instance.graphicConfig.spriteMapProperty.value.layout
    println("cur Val:" + ProgramState.instance.graphicConfig.spriteMapProperty.value)
    control.appendChild(EvaHtmlFactory.createRadioButtonForm(ProgramState.instance.graphicConfig.spriteMapProperty, func))
    control

  }

  override def mainAreaTileMapController: TileMapController = TileMapController.noopController

}
