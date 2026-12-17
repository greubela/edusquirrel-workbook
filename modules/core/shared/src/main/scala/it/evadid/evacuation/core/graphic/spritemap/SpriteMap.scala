package it.evadid.evacuation.core.graphic.spritemap

import it.evadid.evacuation.core.graphic.sprites.traits.Sprite

trait SpriteMap {
  val name: String
  val spriteSize: Int
  val sprites: List[Sprite]
  val id: SpriteMapResourceIdentifier
  /** The directory holding evacuationGrid's `img/` folder, ending with a slash. */
  val resourceRoot: String

  def getFullSpritePath(frameData: FrameData): String = {
    if (id.folderName.isDefined) resourceRoot + "img/tiles/" + name + "/" + id.folderName.get + "/" + frameData.filename + ".png"
    else resourceRoot + "img/tiles/" + name + "/" + spriteSize + "/" + frameData.filename + ".png"
  }

}

object SpriteMap {

}
