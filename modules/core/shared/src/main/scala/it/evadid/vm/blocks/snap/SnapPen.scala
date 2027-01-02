package it.evadid.vm.blocks.snap

import it.evadid.core.datastructures.font.AppFont
import it.evadid.core.datastructures.vectorShapes.svg.CanvasSvg
import it.evadid.core.datastructures.vectorShapes.svg.CanvasSvg.{GradientShape, Line, Look, Paint, Shadow, TextAnchor, Transform}

/** Draws on `svg` with coordinates from `x`, `y`, as Snap draws each part of a block from its own top left corner. */
private[snap] final case class SnapPen(svg: CanvasSvg, x: Double = 0, y: Double = 0, alpha: Double = 1) {
  def at(dx: Double, dy: Double): SnapPen = copy(x = x + dx, y = y + dy)

  /** What `draw` adds, seen from here again. */
  def from(dx: Double, dy: Double)(draw: SnapPen => SnapPen): SnapPen = draw(at(dx, dy)).copy(x = x, y = y)

  /** What `draw` adds, limited to `width` by `height` from here. */
  def within(width: Double, height: Double)(draw: SnapPen => SnapPen): SnapPen = {
    val drawn = draw(copy(svg = svg.save.beginPath.rect(0, 0, width, height).clipToPath(Transform(e = x, f = y))))
    drawn.copy(svg = drawn.svg.restore)
  }

  def fill(color: SnapShade, evenOdd: Boolean = false, shadow: Option[Shadow] = None)(path: CanvasSvg => CanvasSvg): SnapPen =
    copy(svg = path(svg.beginPath).fill(look(Paint.Color(color.css), shadow), evenOdd))

  def stroke(color: SnapShade, line: Line, shadow: Option[Shadow] = None)(path: CanvasSvg => CanvasSvg): SnapPen =
    copy(svg = path(svg.beginPath).stroke(look(Paint.Color(color.css), shadow), line))

  /** Strokes an edge one pixel wide whose color runs along `shape` from `start` to `end`. */
  def edge(shape: GradientShape, start: SnapShade, end: SnapShade, shadow: Option[Shadow] = None)(path: CanvasSvg => CanvasSvg): SnapPen = {
    val (drawing, gradient) = svg.withGradient(shape, Vector(0.0 -> start.css, 1.0 -> end.css))
    copy(svg = path(drawing.beginPath).stroke(look(Paint.Gradient(gradient), shadow), SnapPen.EdgeLine))
  }

  /** `text` with its lowest line at `bottom`. */
  def text(text: String, left: Double, bottom: Double, font: AppFont, color: SnapShade, shadow: Option[Shadow] = None): SnapPen =
    copy(svg = svg.fillText(text, left, bottom - font.descent, font.toCssString, TextAnchor.Start, look(Paint.Color(color.css), shadow)))

  private def look(paint: Paint, shadow: Option[Shadow]): Look = Look(paint, Transform(e = x, f = y), alpha, shadow)
}

private[snap] object SnapPen {
  private val EdgeLine = Line(1, "round", "round")
}
