package it.evadid.homepage.webElements.editor.code.snap

import org.scalajs.dom
import scala.scalajs.js.URIUtils.encodeURIComponent

/** Where block `number` lies in a block image, as fractions (0 to 1) of the image's width and height. */
final case class SnapBlockRegion(number: Int, left: Double, top: Double, width: Double, height: Double) {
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
  * blocks. It is plain data, whoever drew it ([[SnapPreviewRenderer]]: Snap itself).
  */
final case class SnapBlockImage(svg: String, width: Int, height: Int, regions: Vector[SnapBlockRegion] = Vector.empty) {
  /** Shows the image in `element`, which takes its size at once, before the browser has decoded it. */
  def showIn(element: dom.HTMLImageElement): Unit = {
    element.width = width
    element.height = height
    element.src = "data:image/svg+xml;charset=utf-8," + encodeURIComponent(svg)
  }
}
