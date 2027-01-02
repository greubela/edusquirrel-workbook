package it.evadid.vm.blocks.snap

import upickle.default.ReadWriter

/** Where block `number` lies in a block image, as fractions (0 to 1) of the image's width and height. */
final case class SnapBlockRegion(number: Int, left: Double, top: Double, width: Double, height: Double) derives ReadWriter {
  def contains(x: Double, y: Double): Boolean = left <= x && x <= left + width && top <= y && y <= top + height
}

object SnapBlockRegion {
  /** The innermost block at `x`, `y` (fractions of the image): the smallest region holding the point, as a C-shaped
    * block's region holds the blocks in its slots.
    */
  def innermostAt(regions: Seq[SnapBlockRegion], x: Double, y: Double): Option[SnapBlockRegion] =
    regions.filter(_.contains(x, y)).minByOption(region => region.width * region.height)
}

/** A Snap project's blocks as an image: an SVG document of `width` by `height` pixels and the places of its numbered
  * blocks.
  */
final case class SnapBlockImage(svg: String, width: Int, height: Int, regions: Vector[SnapBlockRegion] = Vector.empty) derives ReadWriter
