package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.core.datastructures.color.RGBColor
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.util.text.Markup
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene.{Layer, PenColorVariable, layer, lineClasses, penColor, toBoard}

/** A [[TurtleScene]] as a static SVG image: what the interactive board shows before anyone hovers, focuses or enlarges
  * it, in its view, layers and CSS classes, without what that board shows only then (angle sectors, coordinates,
  * the axes' ticks and numbers). Drawing it costs a fraction of building the board, so a page shows its drawings at
  * once and builds a board only for the drawing a learner turns to (`TurtleJsxGraphRenderer` in the client). A download
  * holds the drawing alone ([[file]]).
  *
  * Lines drawn alike, one after the other, are one path: a drawing can have thousands of lines, and the browser styles
  * every element of the page anew when a dialog opens over it or closes.
  */
object TurtleSceneSvg:

  /** The side of the square an unmeasured view is drawn in. */
  private val UnmeasuredSize = 400.0

  /** `scene` drawn in a view of `width` by `height` CSS pixels (a square where unmeasured), filling its container; or
    * why no view can display it ([[TurtleScene.displayBounds]]). Texts the turtle wrote are escaped.
    *
    * The size serves the look alone: texts, marker and axis names keep their size in pixels in every view, and the axes
    * fill the container, as on the board that replaces the image. Its cost for the architecture: core needs a size only
    * the browser can measure, so the caller waits for layout before it draws, and the image suits that one size (in
    * another it is scaled as a whole). This is nice to have, not essential: where the size gets in the way, a fixed
    * `viewBox` scaled by CSS may replace it, with texts and marker that scale along and margins beside the drawing.
    */
  def svg(scene: TurtleScene, width: Double, height: Double): Either[String, String] =
    // `ratio` decides what counts as measured: it treats any other view as square.
    val (viewWidth, viewHeight) =
      if TurtleScene.ratio(width, height) == width / height then (width, height) else (UnmeasuredSize, UnmeasuredSize)
    TurtleScene.displayBounds(scene).map { found =>
      val bounds = TurtleScene.fitToRatio(found, TurtleScene.ratio(viewWidth, viewHeight))
      val view = View(bounds, viewWidth, viewHeight)
      val (left, top, right, bottom) = (bounds(0), bounds(1), bounds(2), bounds(3))

      /** The attribute that shows a line or text in the color its program drew it in, none for ink. */
      def colored(color: Option[RGBColor]): String = penColor(color).fold("")(css => s""" style="$PenColorVariable: $css"""")

      def segment(from: Point[Double], to: Point[Double], classes: String): String =
        view.line(from, to, s"""class="$classes"""")

      def polygon(points: Seq[Point[Double]], classes: String): String =
        s"""<polygon class="$classes" points="${points.map(view.pixel).map(at => s"${number(at.x)},${number(at.y)}").mkString(" ")}"/>"""

      /** `content` at `at` (view coordinates), moved by `dx` and `dy` pixels. */
      def text(at: Point[Double], content: String, classes: String, dx: Double = 0, dy: Double = 0, color: Option[RGBColor] = None): String =
        view.text(at, content, s"""class="$classes"""", colored(color), dx, dy)

      // Each axis runs through the origin across the whole view, its arrow and name at its positive end; the board's
      // ticks and numbers show only while it is explored. The board places a name relative to its own label anchor
      // (`TurtleJsxGraphRenderer.board`), so these offsets are the image's own, chosen to put the names where the board does.
      val arrow = (right - left) / 40
      val xAxis = Option.when(bottom < 0 && 0 < top)(List(
        segment(Point(left, 0), Point(right, 0), "turtle-axis"),
        polygon(Seq(Point(right, 0), Point(right - arrow, arrow / 2), Point(right - arrow, -arrow / 2)), "turtle-axis-arrow"),
        text(Point(right, 0), "x", "turtle-axis-name", dx = -14, dy = -12)))
      val yAxis = Option.when(left < 0 && 0 < right)(List(
        segment(Point(0, bottom), Point(0, top), "turtle-axis"),
        polygon(Seq(Point(0, top), Point(arrow / 2, top - arrow), Point(-arrow / 2, top - arrow)), "turtle-axis-arrow"),
        text(Point(0, top), "y", "turtle-axis-name", dx = -16, dy = 12)))
      val axes = (xAxis.toList ++ yAxis.toList).flatten.map(Layer.Axes -> _)

      def stroke(line: TurtleScene.RenderedLine): String =
        val (start, end) = (view.pixel(toBoard(line.start)), view.pixel(toBoard(line.end)))
        s"M${number(start.x)} ${number(start.y)}L${number(end.x)} ${number(end.y)}"

      /** `lines` from the lowest layer to the highest, a run of lines of one layer with the same look as one path;
        * `look` gives a line's layer and its class and color attributes.
        */
      def paths(lines: Seq[TurtleScene.RenderedLine], look: TurtleScene.RenderedLine => (Int, String)): Seq[(Int, String)] =
        lines.map(line => look(line) -> stroke(line)).sortBy(_._1._1)
          .foldLeft(List.empty[((Int, String), Vector[String])]) {
            case ((drawn, strokes) :: earlier, (next, stroke)) if drawn == next => (drawn, strokes :+ stroke) :: earlier
            case (runs, (next, stroke)) => (next, Vector(stroke)) :: runs
          }.reverse.map { case ((layer, attributes), strokes) => layer -> s"""<path $attributes d="${strokes.mkString}"/>""" }

      val template = paths(scene.template, _ => (Layer.Template, """class="turtle-line turtle-line--template""""))
      val lines = paths(scene.lines, line => (layer(line), s"""class="${lineClasses(line)}"${colored(line.color)}"""))
      val texts = scene.texts.map(label => Layer.Texts -> text(toBoard(label.position), label.text, "turtle-text", color = label.color))
      val heading = for {
        position <- scene.marker.toList
        direction <- scene.heading.toList
        shown <- {
          val drawn = TurtleScene.headingArrow(toBoard(position), direction, bounds)
          List(segment(drawn.shaft._1, drawn.shaft._2, "turtle-heading"), polygon(drawn.head, "turtle-heading-head"))
        }
      } yield Layer.Heading -> shown
      val marker = scene.marker.toList.map { position =>
        val at = view.pixel(toBoard(position))
        Layer.Marker -> s"""<circle class="turtle-marker" cx="${number(at.x)}" cy="${number(at.y)}" r="${TurtleScene.MarkerRadius}"/>"""
      }

      // A stable sort keeps the scene's order within a layer, as the board stacks by creation there.
      val shapes = (axes ++ template ++ lines ++ texts ++ heading ++ marker).sortBy(_._1).map(_._2)
      s"""<svg xmlns="http://www.w3.org/2000/svg" class="turtle-static" viewBox="0 0 ${number(viewWidth)} ${number(viewHeight)}" """ +
        s"""width="100%" height="100%" aria-hidden="true">${shapes.mkString}</svg>"""
    }

  /** The longer side and text size of a [[file]] in pixels. */
  private val FileSize = 1000.0
  private val FileFontSize = 20

  /** `scene` as an image file that stands on its own, without a page's styles: its lines and texts in the colors the
    * program drew them in, black before it set one, on a transparent ground, without axes, template or marker; or why it
    * cannot be displayed. The image has the drawing's shape.
    */
  def file(scene: TurtleScene): Either[String, FileImage] = {
    val drawing = scene.copy(template = Nil, marker = None, heading = None, frame = Nil)
    TurtleScene.displayBounds(drawing).map { bounds =>
      val scale = FileSize / math.max(bounds(2) - bounds(0), bounds(1) - bounds(3))
      val (width, height) = (math.ceil((bounds(2) - bounds(0)) * scale), math.ceil((bounds(1) - bounds(3)) * scale))
      val view = View(TurtleScene.fitToRatio(bounds, width / height), width, height)

      def css(color: Option[RGBColor]): String = color.getOrElse(RGBColor.black).toHex()

      val lines = drawing.lines.map(line => view.line(toBoard(line.start), toBoard(line.end), s"""stroke="${css(line.color)}""""))
      val texts = drawing.texts.map(label => view.text(toBoard(label.position), label.text, s"""fill="${css(label.color)}""""))
      FileImage(s"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${number(width)} ${number(height)}" width="${number(width)}" height="${number(height)}">""" +
        s"""<g stroke-width="${number(FileSize * TurtleScene.LineShare)}" stroke-linecap="round">${lines.mkString}</g>""" +
        s"""<g font-family="sans-serif" font-size="$FileFontSize">${texts.mkString}</g></svg>""", width.toInt, height.toInt)
    }
  }

  /** An SVG document and its size in pixels. */
  final case class FileImage(svg: String, width: Int, height: Int)

  /** Draws in an image of `width` by `height` pixels showing `bounds` (left, top, right, bottom in view coordinates,
    * positive y upwards).
    */
  private final class View(bounds: Array[Double], width: Double, height: Double) {
    def pixel(point: Point[Double]): Point[Double] =
      Point((point.x - bounds(0)) / (bounds(2) - bounds(0)) * width, (bounds(1) - point.y) / (bounds(1) - bounds(3)) * height)

    def line(from: Point[Double], to: Point[Double], look: String): String =
      val (start, end) = (pixel(from), pixel(to))
      s"""<line $look x1="${number(start.x)}" y1="${number(start.y)}" x2="${number(end.x)}" y2="${number(end.y)}"/>"""

    /** `content`, escaped, at `at`, moved by `dx` and `dy` pixels. */
    def text(at: Point[Double], content: String, look: String, color: String = "", dx: Double = 0, dy: Double = 0): String =
      val position = pixel(at)
      s"""<text $look x="${number(position.x + dx)}" y="${number(position.y + dy)}" dominant-baseline="middle"$color>${Markup.escape(content)}</text>"""
  }

  private def number(value: Double): String = TurtleScene.format(math.rint(value * 100) / 100)
