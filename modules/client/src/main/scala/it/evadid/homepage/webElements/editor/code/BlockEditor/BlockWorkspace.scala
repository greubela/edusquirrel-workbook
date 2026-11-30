package it.evadid.homepage.webElements.editor.code.BlockEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.{Bounds, Dimension, Point}
import org.scalajs.dom

/** The mounted element holding the program drawing, and conversions between client, drawing and workspace
  * coordinates. The element is known only while mounted; before that, no pointer is above the drawing.
  */
final class BlockWorkspace {
  import BlockWorkspace.Frame

  private val host = Var(Option.empty[dom.html.Element])

  /** Registers the workspace element while it is mounted. */
  def bind: Modifier[HtmlElement] = onMountUnmountCallback[HtmlElement](context => host.set(Some(context.thisNode.ref)), _ => host.set(None))

  private def frame: Option[Frame] =
    host.now().flatMap(element => Option(element.querySelector(s"svg.${BlockDrawing.programClass}"))).map(Frame.of)

  /** The pointer in drawing coordinates while it is above the workspace, which extends beyond the drawing. */
  def programPoint(event: dom.PointerEvent): Option[Point[Double]] = {
    val pointer = BlockWorkspace.client(event)
    val inside = host.now().exists { element =>
      val rect = element.getBoundingClientRect()
      pointer.x >= rect.left && pointer.x <= rect.right && pointer.y >= rect.top && pointer.y <= rect.bottom
    }
    frame.filter(_ => inside).map(_.toDrawing(pointer))
  }

  /** A length in client pixels as drawing units. */
  def drawingLength(pixels: Double): Double = frame.fold(pixels)(pixels * _.scaleX)

  /** Where a drawing position appears inside the scrolled workspace, for placing popups. */
  def workspacePosition(point: Point[Double]): Point[Double] = (for {
    element <- host.now()
    drawing <- frame
  } yield {
    val origin = element.getBoundingClientRect()
    val shown = drawing.toClient(point)
    Point(shown.x - origin.left + element.scrollLeft, shown.y - origin.top + element.scrollTop)
  }).getOrElse(point)
}

object BlockWorkspace {
  def client(event: dom.PointerEvent): Point[Double] = Point(event.clientX, event.clientY)

  /** A drawing's view box and the client rectangle it is rendered into. */
  private final case class Frame(box: Bounds[Double], rect: dom.DOMRect) {
    val scaleX: Double = if rect.width > 0 && box.width > 0 then box.width / rect.width else 1.0
    private val scaleY = if rect.height > 0 && box.height > 0 then box.height / rect.height else 1.0

    def contains(client: Point[Double]): Boolean =
      client.x >= rect.left && client.x <= rect.right && client.y >= rect.top && client.y <= rect.bottom

    def toDrawing(client: Point[Double]): Point[Double] =
      Point(box.startX + (client.x - rect.left) * scaleX, box.startY + (client.y - rect.top) * scaleY)

    def toClient(drawing: Point[Double]): Point[Double] =
      Point(rect.left + (drawing.x - box.startX) / scaleX, rect.top + (drawing.y - box.startY) / scaleY)
  }

  private object Frame {
    def of(svgElement: dom.Element): Frame = {
      val values = Option(svgElement.getAttribute("viewBox")).getOrElse("0 0 0 0").trim.split("\\s+").map(_.toDouble)
      Frame(Bounds(Point(values(0), values(1)), Dimension(values(2), values(3))), svgElement.getBoundingClientRect())
    }
  }
}
