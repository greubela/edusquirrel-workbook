package it.evadid.evacuation.core.graphic.spritemap

import it.evadid.evacuation.core.datastructures.matrix.{MatrixDimension, MatrixPosition}
import it.evadid.evacuation.core.graphic.sprites.traits.{FloorSprite, Sprite}

trait SpriteMapMetaConfig {

  def positionToId(matrixPosition: MatrixPosition): Int

  def selectorSpriteAtPosition(matrixPosition: MatrixPosition, spriteMap: SpriteMap): Sprite

  def spriteMapSourceDimension: MatrixDimension

  def getEmptySprite(sprites: Seq[Sprite]): FloorSprite

}

