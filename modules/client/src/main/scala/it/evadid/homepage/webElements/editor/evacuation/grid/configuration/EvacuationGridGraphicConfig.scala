package it.evadid.homepage.webElements.editor.evacuation.grid.configuration

import it.evadid.evacuation.evacuationGrid.configuration.*

import it.evadid.core.datastructures.state.State
import it.evadid.evacuation.config.property.DiscreteConfigProperty
import it.evadid.evacuation.config.value.ConfigValue
import it.evadid.evacuation.core.graphic.spritemap.SpriteMapResourceIdentifier
import org.scalajs.dom.document

case class EvacuationGridGraphicConfig() {

  val animationCounter: State[Long] = State(1L)

  val spriteMapProperty: DiscreteConfigProperty[SpriteMapResourceIdentifier] = {
    val configValues = SpriteMapResourceIdentifier.availableSpriteMaps.map(spriteObj => ConfigValue(spriteObj, spriteObj.id, Some(spriteObj.description)))
    DiscreteConfigProperty("graphics", configValues, configValues.find(_.value.id == "default16").get.value, Some("SpriteMap"))
  }

  val vwWidth: State[Int] = State(800)
  val vwHeight: State[Int] = State(600)


  def updateCSSVariables(): Unit = {

    val cssValue = "--nrTabs: 5;\n" +
      "--tileSize: " + spriteMapProperty.value.size + "px;\n" +
      "--manualCols: " + spriteMapProperty.value.desiredColsInSelection + ";\n"

    document.body.style = cssValue

  }


}
