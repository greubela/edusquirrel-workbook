package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.core.datastructures.color.RGBColor
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.util.text.Markup
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene.{Layer, PenColorVariable, layer, lineClasses, penColor, toBoard}

/** A [[TurtleScene]] as a static SVG image: what the interactive board shows before anyone hovers, focuses or enlarges
  * it, in its view, layers and CSS classes, without what that board shows only then (angle sectors, coordinates,
  * the axes' ticks and numbers). Drawing it costs a fraction of building the board, so a page shows its drawings at
  * once and builds a board only for the drawing a learner turns to (`TurtleJsxGraphRenderer` in the client).
  */
object TurtleSceneSvg:

  /** The side of the square an unmeasured view is drawn in. */
  private val UnmeasuredSize = 400.0

  /** `scene` drawn in a view of `width` by `height` CSS pixels (a square where unmeasured), filling its container; or
    * why no view can display it ([[TurtleScene.displayBounds]]). Texts the turtle wrote are escaped.
    */
  def svg(scene: TurtleScene, width: Double, height: Double): Either[String, String] =
    // `ratio` decides what counts as measured: it treats any other view as square.
    val (viewWidth, viewHeight) =
      if TurtleScene.ratio(width, height) == width / height then (width, height) else (UnmeasuredSize, UnmeasuredSize)
    TurtleScene.displayBounds(scene).map { found =>
      val bounds = TurtleScene.fitToRatio(found, TurtleScene.ratio(viewWidth, viewHeight))
      val (left, top, right, bottom) = (bounds(0), bounds(1), bounds(2), bounds(3))

      /** A point in view coordinates (positive y upwards) in the image's pixels. */
      def pixel(point: Point[Double]): Point[Double] =
        Point((point.x - left) / (right - left) * viewWidth, (top - point.y) / (top - bottom) * viewHeight)

      /** The attribute that shows a line or text in the color its program drew it in, none for ink. */
      def colored(color: Option[RGBColor]): String = penColor(color).fold("")(css => s""" style="$PenColorVariable: $css"""")

      def segment(from: Point[Double], to: Point[Double], classes: String, color: Option[RGBColor] = None): String =
        val (start, end) = (pixel(from), pixel(to))
        s"""<line class="$classes" x1="${number(start.x)}" y1="${number(start.y)}" x2="${number(end.x)}" y2="${number(end.y)}"${colored(color)}/>"""

      def polygon(points: Seq[Point[Double]], classes: String): String =
        s"""<polygon class="$classes" points="${points.map(pixel).map(at => s"${number(at.x)},${number(at.y)}").mkString(" ")}"/>"""

      /** `content` at `at` (pixels), moved by `dx` and `dy` pixels. */
      def text(at: Point[Double], content: String, classes: String, dx: Double = 0, dy: Double = 0, color: Option[RGBColor] = None): String =
        s"""<text class="$classes" x="${number(at.x + dx)}" y="${number(at.y + dy)}" dominant-baseline="middle"${colored(color)}>${Markup.escape(content)}</text>"""

      // Each axis runs through the origin across the whole view, its arrow and name at its positive end; the board's
      // ticks and numbers show only while it is explored. The board places a name relative to its own label anchor
      // (`TurtleJsxGraphRenderer.board`), so these offsets are the image's own, chosen to put the names where the board does.
      val arrow = (right - left) / 40
      val xAxis = Option.when(bottom < 0 && 0 < top)(List(
        segment(Point(left, 0), Point(right, 0), "turtle-axis"),
        polygon(Seq(Point(right, 0), Point(right - arrow, arrow / 2), Point(right - arrow, -arrow / 2)), "turtle-axis-arrow"),
        text(pixel(Point(right, 0)), "x", "turtle-axis-name", dx = -14, dy = -12)))
      val yAxis = Option.when(left < 0 && 0 < right)(List(
        segment(Point(0, bottom), Point(0, top), "turtle-axis"),
        polygon(Seq(Point(0, top), Point(arrow / 2, top - arrow), Point(-arrow / 2, top - arrow)), "turtle-axis-arrow"),
        text(pixel(Point(0, top)), "y", "turtle-axis-name", dx = -16, dy = 12)))
      val axes = (xAxis.toList ++ yAxis.toList).flatten.map(Layer.Axes -> _)

      val template = scene.template.map(line =>
        Layer.Template -> segment(toBoard(line.start), toBoard(line.end), "turtle-line turtle-line--template"))
      val lines = scene.lines.map(line => layer(line) -> segment(toBoard(line.start), toBoard(line.end), lineClasses(line), line.color))
      val texts = scene.texts.map(label => Layer.Texts -> text(pixel(toBoard(label.position)), label.text, "turtle-text", color = label.color))
      val heading = for {
        position <- scene.marker.toList
        direction <- scene.heading.toList
        shown <- {
          val drawn = TurtleScene.headingArrow(toBoard(position), direction, bounds)
          List(segment(drawn.shaft._1, drawn.shaft._2, "turtle-heading"), polygon(drawn.head, "turtle-heading-head"))
        }
      } yield Layer.Heading -> shown
      val marker = scene.marker.toList.map { position =>
        val at = pixel(toBoard(position))
        Layer.Marker -> s"""<circle class="turtle-marker" cx="${number(at.x)}" cy="${number(at.y)}" r="${TurtleScene.MarkerRadius}"/>"""
      }

      // A stable sort keeps the scene's order within a layer, as the board stacks by creation there.
      val shapes = (axes ++ template ++ lines ++ texts ++ heading ++ marker).sortBy(_._1).map(_._2)
      s"""<svg xmlns="http://www.w3.org/2000/svg" class="turtle-static" viewBox="0 0 ${number(viewWidth)} ${number(viewHeight)}" """ +
        s"""width="100%" height="100%" aria-hidden="true">${shapes.mkString}</svg>"""
    }

  private def number(value: Double): String = TurtleScene.format(math.rint(value * 100) / 100)
