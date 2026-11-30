package it.evadid.homepage.webElements.editor.code.BlockEditor

import it.evadid.core.datastructures.geometry.{Bounds, Dimension, Point}
import org.scalajs.dom

/** A drawing's view box and the client rectangle it is rendered into, converting between their coordinates. */
private[BlockEditor] final case class BlockWorkspaceFrame(box: Bounds[Double], rect: dom.DOMRect) {
  val scaleX: Double = if rect.width > 0 && box.width > 0 then box.width / rect.width else 1.0
  private val scaleY = if rect.height > 0 && box.height > 0 then box.height / rect.height else 1.0

  def toDrawing(client: Point[Double]): Point[Double] =
    Point(box.startX + (client.x - rect.left) * scaleX, box.startY + (client.y - rect.top) * scaleY)

  def toClient(drawing: Point[Double]): Point[Double] =
    Point(rect.left + (drawing.x - box.startX) / scaleX, rect.top + (drawing.y - box.startY) / scaleY)
}

private[BlockEditor] object BlockWorkspaceFrame {
  def of(svgElement: dom.Element): BlockWorkspaceFrame = {
    val values = Option(svgElement.getAttribute("viewBox")).getOrElse("0 0 0 0").trim.split("\\s+").map(_.toDouble)
    BlockWorkspaceFrame(Bounds(Point(values(0), values(1)), Dimension(values(2), values(3))), svgElement.getBoundingClientRect())
  }
}
