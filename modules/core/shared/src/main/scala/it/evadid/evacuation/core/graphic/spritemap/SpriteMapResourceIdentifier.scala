package it.evadid.evacuation.core.graphic.spritemap

import upickle.default.ReadWriter

/** evacuationGrid's sprite maps: a sprite map's tiles are its `layout`'s (`SpriteMapDefinitions`), so the sprite maps of one
  * layout are interchangeable and differ only in their images, `size` pixels wide, in the folder `folderName` (by default the
  * size) below the layout's. `id` is the name a scenario starts with.
  */
enum SpriteMapResourceIdentifier(val layout: String, val size: Int, val description: String, val folderName: Option[String] = None)
    derives ReadWriter {
  case default1 extends SpriteMapResourceIdentifier("default", 1, "Default (1px)")
  case default3 extends SpriteMapResourceIdentifier("default", 3, "Default (3px)")
  case default5 extends SpriteMapResourceIdentifier("default", 5, "Default (5px)")
  case default16 extends SpriteMapResourceIdentifier("default", 16, "Default (16px)")
  case default32 extends SpriteMapResourceIdentifier("default", 32, "Default (32px)")
  case topdown8 extends SpriteMapResourceIdentifier("topdown", 8, "Topdown (8px) school")
  case topdown16 extends SpriteMapResourceIdentifier("topdown", 16, "Topdown (16px) school")
  case topdown24 extends SpriteMapResourceIdentifier("topdown", 24, "Topdown (24px) technical")
  case topdown32 extends SpriteMapResourceIdentifier("topdown", 32, "Topdown (32px) interior")
  case topdown48 extends SpriteMapResourceIdentifier("topdown", 48, "Topdown (48px) horror")

  def id: String = toString

  val desiredColsInSelection: Int = if (layout == "default") 9 else 7
}

object SpriteMapResourceIdentifier {

  /** The sprite maps of `layout`, smallest first. */
  def ofLayout(layout: String): Seq[SpriteMapResourceIdentifier] = values.toSeq.filter(_.layout == layout).sortBy(_.size)

  /** The first sprite map of `layout` whose images are `size` pixels wide. */
  def getFrom(layout: String, size: Int): Option[SpriteMapResourceIdentifier] = values.find(id => id.size == size && id.layout == layout)

  def getFrom(id: String): Option[SpriteMapResourceIdentifier] = values.find(_.id == id)

  /** The largest sprite map of `layout` that draws `cols` tiles within `width` pixels, or its smallest if none does. */
  def fitting(layout: String, cols: Int, width: Double): Option[SpriteMapResourceIdentifier] = {
    val maps = ofLayout(layout)
    maps.filter(_.size * cols <= width).lastOption.orElse(maps.headOption)
  }

}
