package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.core.datastructures.color.RGBColor
import it.evadid.core.datastructures.geometry.Point
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleGraphic}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGradingLogic.{GradingLine, TurtleGraphicComparison, TurtleLineStatus}
import upickle.default.*

/** What a turtle drawing shows: its lines with their results against a target, the angles of its turns, and optionally
  * the turtle's position and heading, a frame that stays visible, the target as a band beneath and the turtle's texts.
  * Every view draws it the same way ([[TurtleScene]]'s geometry): the static image ([[TurtleSceneSvg]]) and the
  * interactive board in the client.
  *
  * Scene coordinates follow TurtlePathBuilder's SVG convention (positive y points downwards); views show them with
  * positive y upwards ([[TurtleScene.toBoard]]).
  *
  * `marker` shows the turtle's position, e.g. after the current step of a replay, and `heading` (degrees, 0 pointing
  * right, counterclockwise) adds an arrow from it in the direction the turtle looks. `frame` lists points that stay
  * visible whatever is drawn, so a partial or empty program does not zoom in. `template` is the target drawn as a broad
  * band beneath everything else. `texts` are what the turtle wrote.
  */
final case class TurtleScene(lines: Seq[TurtleScene.RenderedLine], angles: Seq[TurtleScene.RenderedAngle],
    marker: Option[Point[Double]] = None, frame: Seq[Point[Double]] = Nil, texts: Seq[TurtleGraphic.Label] = Nil,
    heading: Option[Double] = None, template: Seq[TurtleScene.RenderedLine] = Nil) derives ReadWriter

object TurtleScene:

  /** A line segment used as the expected result of a turtle exercise. */
  final case class LineToRender[T: Fractional](start: Point[T], end: Point[T], jump: Boolean = false)

  object LineToRender {
    given [T: Fractional : ReadWriter]: ReadWriter[LineToRender[T]] =
      upickle.default.readwriter[(Point[T], Point[T], Boolean)].bimap(
        value => (value.start, value.end, value.jump),
        value => LineToRender(value._1, value._2, value._3))
  }

  enum LineResult derives ReadWriter:
    case Correct, Unexpected, Duplicate, WrongColor, Missing, Neutral
    /** Step-by-step replay: the segment drawn by the current step, and segments of later steps. */
    case Current, Upcoming

  /** `color` is the pen color the program drew the line in, where a view is to show it: only [[LineResult.Neutral]] lines
    * appear in it, every other result has a color of its own.
    */
  final case class RenderedLine(start: Point[Double], end: Point[Double], result: LineResult, jump: Boolean, color: Option[RGBColor] = None) derives ReadWriter

  /** The CSS color a line or text drawn in `color` appears in; none for the ink color, which follows the page's theme. Black,
    * the turtle's first color, is ink, so that it stays visible on a dark surface.
    */
  def penColor(color: Option[RGBColor]): Option[String] = color.filterNot(_ == RGBColor.black).map(_.toHex())

  /** The CSS variable a view sets on a line or text to show it in its [[penColor]] instead of ink. */
  val PenColorVariable = "--turtle-own"

  /** `graphic`'s texts in ink, for a comparison, whose colors are results. */
  private def inkLabels(graphic: TurtleGraphic): Seq[TurtleGraphic.Label] = graphic.renderLabels.map(_.copy(color = None))

  final case class RenderedAngle(vertex: Point[Double], fromHeading: Double, degrees: Double, lineBefore: Int, lineAfter: Int) derives ReadWriter

  /** `graphic`'s drawn lines as a template band. */
  def template(graphic: TurtleGraphic): Seq[RenderedLine] =
    graphic.renderMovements.filterNot(_.jump).map(movement => RenderedLine(movement.start, movement.end, LineResult.Neutral, jump = false))

  private def graphic[T: Fractional](program: Seq[TurtleCommand[T]]): TurtleGraphic = {
    val numeric = summon[Fractional[T]]
    TurtleGraphic.TurtleGraphicProgram(program.map(command =>
      command.mapNumbers(numeric.toDouble)))
  }

  private def renderedLines(lines: Seq[GradingLine]): Seq[RenderedLine] = lines.map { graded =>
    val result = graded.status match
      case TurtleLineStatus.CORRECT => LineResult.Correct
      case TurtleLineStatus.EXPECTED_BUT_MISSING => LineResult.Missing
      case TurtleLineStatus.EXISTING_BUT_UNEXPECTED => LineResult.Unexpected
      case TurtleLineStatus.DUPLICATE => LineResult.Duplicate
      case TurtleLineStatus.WRONG_COLOR => LineResult.WrongColor
    RenderedLine(graded.line.start, graded.line.end, result, graded.jump)
  }

  private def renderedAngles(angles: Seq[TurtleGraphic.Angle]): Seq[RenderedAngle] = angles.map { angle =>
    RenderedAngle(angle.vertex, angle.fromHeading, angle.degrees, angle.lineBefore, angle.lineAfter)
  }.toList

  /** The scene of `program` against `expected` lines, matched as `exact` says ([[TurtleGradingLogic.compareLines]]). */
  def buildScene[T: Fractional](program: Seq[TurtleCommand[T]], expected: Seq[LineToRender[T]],
      exact: LineMatching.Exact = LineMatching.Exact()): TurtleScene = {
    val actual = graphic(program)
    val targets = expected.map(line => TurtleGraphic.Movement(line.start.toDouble, line.end.toDouble, line.jump))
    TurtleScene(renderedLines(TurtleGradingLogic.compareLines(actual.renderMovements, targets, exact, colors = false)),
      renderedAngles(actual.renderAngles), texts = inkLabels(actual))
  }

  /** The scene of `program` against `expected`, compared as `comparison` says. */
  def buildScene[T: Fractional](program: Seq[TurtleCommand[T]], expected: TurtleGraphic, comparison: ShapeComparison): TurtleScene =
    buildScene(TurtleGraphicComparison(graphic(program), expected, comparison))

  def buildScene(comparison: TurtleGraphicComparison): TurtleScene =
    TurtleScene(renderedLines(comparison.difference), renderedAngles(comparison.angles), texts = inkLabels(comparison.actual),
      template = template(comparison.expected))

  /** The drawing of `commands` after the first `step` of them: the lines of command `step` stand out, later ones are faint,
    * so that the view keeps its bounds, and the marker shows the turtle's position and heading; `template` lies beneath.
    */
  def step(commands: Seq[TurtleCommand[Double]], step: Int, template: Option[TurtleGraphic] = None): TurtleScene = {
    def graphic(count: Int) = TurtleGraphic.TurtleGraphicProgram(commands.take(count))

    val done = graphic(step)
    val drawn = done.renderMovements
    val before = if step == 0 then Nil else graphic(step - 1).renderMovements
    val newFrom = if drawn.startsWith(before) then before.size else drawn.size
    val all = TurtleGraphic.TurtleGraphicProgram(commands).renderMovements
    val upcoming = if all.startsWith(drawn) then all.drop(drawn.size) else Nil
    val lines = drawn.zipWithIndex.map { (movement, index) =>
      RenderedLine(movement.start, movement.end, if index >= newFrom then LineResult.Current else LineResult.Neutral, movement.jump)
    } ++ upcoming.map(movement => RenderedLine(movement.start, movement.end, LineResult.Upcoming, movement.jump))
    val angles = done.renderAngles.map(angle =>
      RenderedAngle(angle.vertex, angle.fromHeading, angle.degrees, angle.lineBefore, angle.lineAfter))
    val (position, heading) = TurtleGraphic.pose(commands.take(step))
    TurtleScene(lines, angles, Some(position), texts = done.renderLabels, heading = Some(heading),
      template = template.fold(Nil)(TurtleScene.template))
  }

  /** The layers of a drawing, from the bottom. Each object names its layer here, so one place decides how every view
    * stacks: the axes, above them the template, the angle sectors, the lines (see [[layer]]), the points
    * labelled near the pointer, the turtle's texts, its heading arrow and its position, and on top the degrees of the
    * angles. They are JSXGraph's layers (0 to 19; its defaults use 0 to 9), which stacks its objects by layer first and
    * by creation only within a layer.
    */
  object Layer:
    val Axes = 2
    val Template = 3
    val Angles = 4
    val Lines = 10
    val Points = 15
    val Texts = 16
    val Heading = 17
    val Marker = 18
    val AngleLabels = 19

  /** The layer a line is drawn in, from the bottom: pen-up travel, the drawing itself, its deviations from the target,
    * later steps and, whatever kind of move it is, the current step.
    */
  def layer(line: RenderedLine): Int =
    Layer.Lines + (line.result match
      case LineResult.Current => 4
      case _ if line.jump => 0
      case LineResult.Neutral | LineResult.Correct | LineResult.Missing => 1
      case LineResult.Unexpected | LineResult.Duplicate | LineResult.WrongColor => 2
      case LineResult.Upcoming => 3)

  /** CSS classes of a rendered segment: its result and, for pen-up travel, the dashed jump style. */
  def lineClasses(line: RenderedLine): String =
    val resultClass = line.result match
      case LineResult.Correct => "turtle-line--correct"
      case LineResult.Unexpected => "turtle-line--unexpected"
      case LineResult.Duplicate => "turtle-line--duplicate"
      case LineResult.WrongColor => "turtle-line--wrong-color"
      case LineResult.Missing => "turtle-line--missing"
      case LineResult.Neutral => "turtle-line--neutral"
      case LineResult.Current => "turtle-line--current"
      case LineResult.Upcoming => "turtle-line--upcoming"
    s"turtle-line $resultClass" + (if line.jump then " turtle-line--jump" else "")

  /** The radius, in pixels, of the dot showing the turtle's position. */
  val MarkerRadius = 5

  /** The turtle's heading arrow in view coordinates: a shaft from the turtle to the base of a filled head. */
  final case class HeadingArrow(shaft: (Point[Double], Point[Double]), head: List[Point[Double]])

  /** The turtle's heading arrow from `position` (view coordinates) towards `heading` (degrees, counterclockwise), in a view
    * of `bounds` (left, top, right, bottom): a twelfth of the view's width long.
    */
  def headingArrow(position: Point[Double], heading: Double, bounds: Array[Double]): HeadingArrow =
    headingArrow(position, heading, (bounds(2) - bounds(0)) / 12.0)

  /** An arrow of `length` from `position` (view coordinates) towards `heading` (degrees, counterclockwise). */
  def headingArrow(position: Point[Double], heading: Double, length: Double): HeadingArrow =
    val radians = math.toRadians(heading)
    val (dx, dy) = (math.cos(radians), math.sin(radians))
    val tip = Point(position.x + dx * length, position.y + dy * length)
    val base = Point(tip.x - dx * length * 0.45, tip.y - dy * length * 0.45)
    val halfWidth = length * 0.28
    val left = Point(base.x - dy * halfWidth, base.y + dx * halfWidth)
    val right = Point(base.x + dy * halfWidth, base.y - dx * halfWidth)
    HeadingArrow((position, base), List(tip, left, right, tip))

  final case class AngleSector(first: Point[Double], last: Point[Double], degrees: Double)

  /** Rays point away from the vertex along both adjacent segments. Coordinates
    * are converted to view coordinates here, and ordered to select the smaller sector.
    */
  def angleSector(scene: TurtleScene, angle: RenderedAngle, radius: Double): AngleSector =
    val vertex = toBoard(angle.vertex)

    def ray(endpoint: Point[Double]): Point[Double] =
      val dx = endpoint.x - angle.vertex.x
      val dy = angle.vertex.y - endpoint.y
      val length = math.hypot(dx, dy)
      Point(vertex.x + dx / length * radius, vertex.y + dy / length * radius)

    // Matching accepts reversed segments, so select the endpoint away from the
    // vertex rather than assuming the matched line's traversal direction.
    def otherEndpoint(line: RenderedLine): Point[Double] =
      def distance(point: Point[Double]): Double = math.hypot(point.x - angle.vertex.x, point.y - angle.vertex.y)

      if distance(line.start) >= distance(line.end) then line.start else line.end

    val incoming = ray(otherEndpoint(scene.lines(angle.lineBefore)))
    val outgoing = ray(otherEndpoint(scene.lines(angle.lineAfter)))
    val from = math.atan2(incoming.y - vertex.y, incoming.x - vertex.x)
    val to = math.atan2(outgoing.y - vertex.y, outgoing.x - vertex.x)
    val fullTurn = 2.0 * math.Pi
    val sweep = ((to - from) % fullTurn + fullTurn) % fullTurn
    if sweep <= math.Pi then AngleSector(incoming, outgoing, math.toDegrees(sweep))
    else AngleSector(outgoing, incoming, math.toDegrees(fullTurn - sweep))

  /** Angles with their scene index. Hundreds of repeated angle sectors obscure dense stitch patterns: there,
    * only one representative of each turn is kept.
    */
  def visibleAngles(angles: Seq[RenderedAngle]): Seq[(RenderedAngle, Int)] =
    val angleEntries = angles.zipWithIndex
    if angleEntries.size <= 128 then angleEntries
    else angleEntries.groupBy { case (angle, _) => math.round(angle.degrees * 1e6) }
      .values.map(_.head).toList.sortBy(_._2)

  /** A sector fits both adjacent segments and stays small relative to the view's width. */
  def sectorRadius(scene: TurtleScene, angle: RenderedAngle, bounds: Array[Double]): Double =
    def length(line: RenderedLine): Double = math.hypot(line.end.x - line.start.x, line.end.y - line.start.y)

    math.min((bounds(2) - bounds(0)) / 18.0,
      math.min(length(scene.lines(angle.lineBefore)), length(scene.lines(angle.lineAfter))) / 4.0)

  /** Closed outline of an angle sector in view coordinates: vertex, arc from `first` to `last`, vertex. */
  def sectorOutline(vertex: Point[Double], sector: AngleSector, radius: Double): List[Point[Double]] =
    val start = math.atan2(sector.first.y - vertex.y, sector.first.x - vertex.x)
    val sweep = math.toRadians(sector.degrees)
    val steps = math.max(8, math.ceil(sector.degrees / 5.0).toInt)
    val arc = (0 to steps).map { step =>
      val angle = start + sweep * step / steps
      Point(vertex.x + radius * math.cos(angle), vertex.y + radius * math.sin(angle))
    }.toList
    vertex :: arc ::: List(vertex)

  /** The angle's label sits outside its arc, on the sector's bisector. */
  def sectorLabelPosition(vertex: Point[Double], sector: AngleSector, radius: Double): Point[Double] =
    val middle = math.atan2(sector.first.y - vertex.y, sector.first.x - vertex.x) + math.toRadians(sector.degrees) / 2
    Point(vertex.x + 1.6 * radius * math.cos(middle), vertex.y + 1.6 * radius * math.sin(middle))

  /** Scene coordinates (positive y downwards) in view coordinates (positive y upwards). */
  def toBoard(point: Point[Double]): Point[Double] = Point(point.x, -point.y)

  /** The view's bounds (left, top, right, bottom in view coordinates) around the scene, or why no view can display it
    * (non-finite coordinates, or a range beyond what doubles can measure).
    */
  def displayBounds(scene: TurtleScene): Either[String, Array[Double]] =
    val points = (scene.lines ++ scene.template).flatMap(line => List(line.start, line.end)) ++ scene.marker ++ scene.frame ++
      scene.texts.map(_.position)
    if points.exists(point => !point.x.isFinite || !point.y.isFinite) then Left("The drawing contains non-finite coordinates.")
    else
      val bounds = boundingBox(points.map(toBoard))
      if bounds.exists(!_.isFinite) || !((bounds(2) - bounds(0)).isFinite && (bounds(1) - bounds(3)).isFinite) ||
        bounds(2) <= bounds(0) || bounds(1) <= bounds(3) then Left("The drawing exceeds the supported display range.")
      else Right(bounds)

  /** A drawn line's width in a downloaded file as a share of the view's longer side: as a preview on the page shows it, where
    * a line 3 pixels wide (`--space-xs`) stands in a view about 300 pixels high.
    */
  val LineShare = 0.01

  /** The width of `scene`'s lines in its own units where they take [[LineShare]] of the view. */
  def lineWidth(scene: TurtleScene): Either[String, Double] =
    displayBounds(scene).map(bounds => math.max(bounds(2) - bounds(0), bounds(1) - bounds(3)) * LineShare)

  /** The aspect ratio of a view `width` by `height`; an unmeasured view counts as square. */
  def ratio(width: Double, height: Double): Double =
    if width.isFinite && height.isFinite && width > 0 && height > 0 then width / height else 1.0

  /** `bounds` (left, top, right, bottom) widened along one axis so that width / height equals `ratio`, around the same
    * centre. A drawing whose shape differs from its view's (e.g. wide on a square view) is shown whole, not cut off.
    */
  def fitToRatio(bounds: Array[Double], ratio: Double): Array[Double] =
    val (dx, dy) = (bounds(2) - bounds(0), bounds(1) - bounds(3))
    val (centreX, centreY) = ((bounds(0) + bounds(2)) / 2, (bounds(1) + bounds(3)) / 2)
    val (width, height) = if dx / dy >= ratio then (dx, dx / ratio) else (dy * ratio, dy)
    Array(centreX - width / 2, centreY + height / 2, centreX + width / 2, centreY - height / 2)

  /** The keys of `positions` within `reach` of `pointer`, nearest first. */
  def nearby[K](positions: Map[K, Point[Double]], pointer: Point[Double], reach: Double): Seq[K] =
    positions.toSeq.map((key, position) => key -> math.hypot(position.x - pointer.x, position.y - pointer.y))
      .filter(_._2 <= reach).sortBy(_._2).map(_._1)

  /** A scene point's coordinates as the axes show them (positive y upwards). */
  def coordinateLabel(point: Point[Double]): String =
    val shown = toBoard(point)
    s"(${format(shown.x)}, ${format(shown.y)})"

  /** `value` rounded to three decimals, without a fraction where it is whole. */
  def format(value: Double): String =
    val rounded = math.rint(value * 1000.0) / 1000.0
    if rounded == rounded.toLong then rounded.toLong.toString else rounded.toString

  private def boundingBox(points: Seq[Point[Double]]): Array[Double] =
    if points.isEmpty then Array(-10.0, 10.0, 10.0, -10.0)
    else
      val xs = points.map(_.x);
      val ys = points.map(_.y)
      val span = math.max(math.max(xs.max - xs.min, ys.max - ys.min), 1.0)
      val padding = span * 0.12
      Array(xs.min - padding, ys.max + padding, xs.max + padding, ys.min - padding)
