package it.evadid.homepage.webElements.basic

import it.evadid.core.datastructures.geometry.Point
import org.scalajs.dom

/** Where a pointer event is in a drawing's own coordinates, and how much of them one pixel of the page covers. */
final case class DrawingPointer(at: Point[Double], perPixel: Double)

object DrawingPointer {
  /** The place of `event` in `drawing`, whose own coordinates run from 0 to `width` and `height`, however large the page
    * shows it.
    */
  def of(event: dom.MouseEvent, drawing: dom.Element, width: Double, height: Double): DrawingPointer = {
    val shown = drawing.getBoundingClientRect()
    val scaleX = if shown.width > 0 then width / shown.width else 1.0
    val scaleY = if shown.height > 0 then height / shown.height else 1.0
    DrawingPointer(Point((event.clientX - shown.left) * scaleX, (event.clientY - shown.top) * scaleY), scaleX)
  }
}
