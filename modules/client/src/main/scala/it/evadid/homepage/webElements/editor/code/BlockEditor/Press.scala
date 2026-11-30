package it.evadid.homepage.webElements.editor.code.BlockEditor

import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.vectorShapes.blocks.BlockRole

/** A pointer press in client coordinates; it becomes a drag once it moved past the threshold.
  * `clicked` is the value or assignment target pressed, `overProgram` the pointer in the program drawing's
  * coordinates while it is above the workspace, `origin` where a program statement was pressed, and `reach` the
  * detach distance in drawing units.
  */
final case class Press(source: Option[DragSource], clicked: Option[BlockRole], start: Point[Double], current: Point[Double],
                       active: Boolean, overProgram: Option[Point[Double]], origin: Option[Point[Double]], reach: Double) {
  def movedTo(point: Point[Double], inProgram: Option[Point[Double]]): Press =
    copy(current = point, overProgram = inProgram,
      active = active || (source.nonEmpty && point.distanceToSquared(start) > BlockDragging.threshold * BlockDragging.threshold))
}
