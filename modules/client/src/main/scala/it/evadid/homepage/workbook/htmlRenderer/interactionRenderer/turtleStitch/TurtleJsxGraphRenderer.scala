package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.{Loadable, LoadableSignals}
import it.evadid.homepage.webElements.basic.{PreviewTurns, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.ContentFrame
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGradingLogic
import it.evadid.vm.execution.turtle.TurtleGraphic
import TurtleGradingLogic.{GradingLine, TurtleGraphicComparison, TurtleLineStatus}
import it.evadid.facades
import it.evadid.facades.JSXGraph
import org.scalajs.dom
import upickle.default.*

import scala.scalajs.concurrent.JSExecutionContext
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.util.control.NonFatal
import scala.util.{Failure, Success, Try}


/** Renders and compares a turtle trace on a JSXGraph board.
  *
  * JSXGraph must be loaded by the host page (`JXG` must be available globally).
  * Scene coordinates follow TurtlePathBuilder's SVG convention (positive y points downwards).
  * They are converted to JSXGraph's upward-positive coordinates when displayed.
  */
object TurtleJsxGraphRenderer:

  /** The label of a board's button that returns it to its initial view; each caller puts it into words. */
  val ResetViewLabel: LanguageMapContentId = InteractionEditorLabel.Editor("ResetView")

  def render[T: Fractional](program: Signal[Seq[TurtleCommand[T]]], graphic: TurtleGraphic, resetText: Signal[String]): Modifier[HtmlElement] =
    render(program.map(commands => buildScene(commands, graphic)), "Turtle drawing", resetText)

  /** Stitch reproduction accepts any pen-up route between the drawn segments. */
  def renderStrokes[T: Fractional](program: Signal[Seq[TurtleCommand[T]]], expected: TurtleGraphic, resetText: Signal[String]): Modifier[HtmlElement] =
    render(program.map(commands => buildScene(commands, expected, 1e-7, gradeJumps = false)), "Turtle drawing", resetText)

  def render[T: Fractional](program: Seq[TurtleCommand[T]], expected: TurtleGraphic, resetText: Signal[String]): Element =
    render(buildScene(program, expected), "Turtle drawing", resetText)

  def render[T: Fractional](program: Seq[TurtleCommand[T]], expected: Seq[LineToRender[T]], resetText: Signal[String]): Element =
    render(buildScene(program, expected), "Turtle drawing", resetText)

  /** Inserts one panel per scene. Each new scene replaces the whole panel with a fresh board: a reused JSXGraph
    * board does not return to its default view (zoom, bounds). An unchanged scene keeps its panel.
    */
  def render(scenes: Signal[Scene], title: String, resetText: Signal[String]): Modifier[HtmlElement] =
    child <-- scenes.distinct.map(scene => render(scene, title, resetText))

  /** A panel drawing `scene` on its own board, created once the library is loaded and released on unmount. Its button
    * named `resetText` (in the content frame's corner row, left of its enlarge button) returns the board from
    * zooming and panning to its initial view, as a double click does.
    */
  def render(scene: Scene, title: String, resetText: Signal[String]): Element = render(scene, Val(title), resetText)

  /** As above, with a title that may change (e.g. with the user's language): a new title only relabels the board,
    * which keeps its drawing, zoom and bounds.
    */
  def render(scene: Scene, title: Signal[String], resetText: Signal[String]): Element = {
    val board = Var(Option.empty[Shown])
    val reset = button(typ := "button", cls := "turtle-board__reset", aria.label <-- resetText, L.title <-- resetText,
      UiIcon.ResetView.element,
      // A press on the button must not start panning the board under it.
      onMouseDown.stopPropagation --> (_ => ()), new EventProp[dom.PointerEvent]("pointerdown").stopPropagation --> (_ => ()),
      onDblClick.stopPropagation --> (_ => ()),
      onClick --> (_ => board.now().foreach(_.resetView())))

    def show(container: dom.html.Div, title: String, size: PreviewTurns.Size): Unit =
      Try(render(container, scene, title, Some(size).filter(_.width > 0))) match {
        case Success(created) =>
          board.set(Some(created))
          // JSXGraph empties its container when it creates the board. The button then joins the corner row of the
          // content frame around the board, left of its enlarge button, or else stands in the board's own corner.
          Option(container.closest(".content-frame")).flatMap(frame => Option(frame.querySelector(s":scope > .${ContentFrame.ControlsClass}")))
            .fold(container.appendChild(reset.ref))(controls => controls.insertBefore(reset.ref, controls.firstChild))
          container.classList.remove("turtle-gradig-panel--unavailable")
          container.setAttribute("aria-busy", "false")
        case Failure(error) => showError(container, error)
      }

    div(
      cls := "turtle-gradig-panel",
      aria.busy := true,
      reset,
      // A section's boards draw one per browser task, those near the visible area first ([[PreviewTurns]]).
      onMountBind(context => libraryLoaded.combineWith(title.map(boardTitle).distinct,
        Signal.fromFuture(PreviewTurns.turnFor(context.thisNode.ref, context.owner))(using JSExecutionContext.queue)) --> {
        case (Loadable.Ready(_), text, turn) =>
          // JSXGraph shows the board's title only as the container's label.
          if board.now().nonEmpty then context.thisNode.ref.setAttribute("aria-label", text)
          else turn.foreach(show(context.thisNode.ref, text, _))
        case (Loadable.Failed(error), _, _) => showError(context.thisNode.ref, error)
        case (Loadable.Pending, _, _) => ()
      }),
      onUnmountCallback { _ =>
        // The button may stand in the frame's corner row, outside the panel.
        reset.ref.remove()
        board.now().foreach(shown => JSXGraph.free(shown.board))
        board.set(None)
      }
    )
  }

  private def boardTitle(title: String): String = Option(title).map(_.trim).filter(_.nonEmpty).getOrElse("Turtle drawing")

  /** Loads JSXGraph on demand; the signal completes with the loading outcome. */
  private def libraryLoaded: Signal[Loadable[Unit]] = {
    import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
    if facades.JSXGraph.available then Val(Loadable.Ready(()))
    else Try(facades.JSXGraph.preload()).fold(error => Val(Loadable.failed(error)), LoadableSignals.fromFuture)
  }

  private def showError(container: dom.html.Div, error: Throwable): Unit = {
    container.setAttribute("aria-busy", "false")
    container.classList.add("turtle-gradig-panel--unavailable")
    container.textContent = error match {
      case _: IllegalArgumentException => "This drawing is outside the supported display range."
      case _ => "The drawing preview is unavailable. Try reloading the page."
    }
  }

  /** A line segment used as the expected result of a turtle exercise. */
  final case class LineToRender[T: Fractional](start: Point[T], end: Point[T], jump: Boolean = false)

  object LineToRender {
    given [T: Fractional : ReadWriter]: ReadWriter[LineToRender[T]] =
      upickle.default.readwriter[(Point[T], Point[T], Boolean)].bimap(
        value => (value.start, value.end, value.jump),
        value => LineToRender(value._1, value._2, value._3))
  }


  enum LineResult:
    case Correct, Unexpected, Duplicate, Missing, Neutral
    /** Step-by-step replay: the segment drawn by the current step, and segments of later steps. */
    case Current, Upcoming

  final case class RenderedLine(start: Point[Double], end: Point[Double], result: LineResult, jump: Boolean)

  final case class RenderedAngle(vertex: Point[Double], fromHeading: Double, degrees: Double, lineBefore: Int, lineAfter: Int)

  /** `marker` shows the turtle's position, e.g. after the current step of a replay, and `heading` (degrees,
    * 0 pointing right, counterclockwise) adds an arrow from it in the direction the turtle looks. `frame` lists
    * points that stay visible whatever is drawn, so a partial or empty program does not zoom in. `template` is the
    * target drawn as a broad band beneath everything else. `texts` are what the turtle wrote.
    */
  final case class Scene(lines: Seq[RenderedLine], angles: Seq[RenderedAngle], marker: Option[Point[Double]] = None,
      frame: Seq[Point[Double]] = Nil, texts: Seq[TurtleGraphic.Label] = Nil, heading: Option[Double] = None,
      template: Seq[RenderedLine] = Nil)

  /** `graphic`'s drawn lines as a template band. */
  def template(graphic: TurtleGraphic): Seq[RenderedLine] =
    graphic.renderMovements.filterNot(_.jump).map(movement => RenderedLine(movement.start, movement.end, LineResult.Neutral, jump = false))

  /** The JSXGraph layers of a drawing, from the bottom. JSXGraph stacks its objects by layer first (one SVG group per
    * layer) and by creation only within a layer, and its default layers put every curve (the angle sectors, the head
    * of the heading arrow) beneath every segment and every point above them. So each object names its layer here, and
    * one place decides how every view stacks: above the grid and the axes the template, the angle sectors, the lines
    * (see [[layer]]), the points labelled near the pointer, the turtle's texts, its heading arrow and its position, and
    * on top the degrees of the angles. JSXGraph has 20 layers (0 to 19); the defaults use 0 to 9.
    */
  private[turtleStitch] object Layer:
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
  private[turtleStitch] def layer(line: RenderedLine): Int =
    Layer.Lines + (line.result match
      case LineResult.Current => 4
      case _ if line.jump => 0
      case LineResult.Neutral | LineResult.Correct | LineResult.Missing => 1
      case LineResult.Unexpected | LineResult.Duplicate => 2
      case LineResult.Upcoming => 3)

  /** The turtle's heading arrow in JSXGraph coordinates: a shaft from the turtle to the base of a filled head. */
  private[turtleStitch] final case class HeadingArrow(shaft: (Point[Double], Point[Double]), head: List[Point[Double]])

  /** An arrow of `length` from `position` (JSXGraph coordinates) towards `heading` (degrees, counterclockwise). */
  private[turtleStitch] def headingArrow(position: Point[Double], heading: Double, length: Double): HeadingArrow =
    val radians = math.toRadians(heading)
    val (dx, dy) = (math.cos(radians), math.sin(radians))
    val tip = Point(position.x + dx * length, position.y + dy * length)
    val base = Point(tip.x - dx * length * 0.45, tip.y - dy * length * 0.45)
    val halfWidth = length * 0.28
    val left = Point(base.x - dy * halfWidth, base.y + dx * halfWidth)
    val right = Point(base.x + dy * halfWidth, base.y - dx * halfWidth)
    HeadingArrow((position, base), List(tip, left, right, tip))

  private[turtleStitch] final case class AngleSector(first: Point[Double], last: Point[Double], degrees: Double)

  /** Rays point away from the vertex along both adjacent segments. Coordinates
    * are converted to JSXGraph here, and ordered to select the smaller sector.
    */
  private[turtleStitch] def angleSector(scene: Scene, angle: RenderedAngle, radius: Double): AngleSector =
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
    RenderedLine(graded.line.start, graded.line.end, result, graded.jump)
  }

  private def renderedAngles(angles: Seq[TurtleGraphic.Angle]): Seq[RenderedAngle] = angles.map { angle =>
    RenderedAngle(angle.vertex, angle.fromHeading, angle.degrees, angle.lineBefore, angle.lineAfter)
  }.toList

  /** JSXGraph projects the shared-core geometry and grading result into display objects. */
  def buildScene[T: Fractional](program: Seq[TurtleCommand[T]], expected: Seq[LineToRender[T]], tolerance: Double = 1e-7, gradeJumps: Boolean = true): Scene = {
    val actual = graphic(program)
    val targets = expected.map(line => TurtleGraphic.Movement(line.start.toDouble, line.end.toDouble, line.jump))
    Scene(renderedLines(TurtleGradingLogic.compareLines(actual.renderMovements, targets, tolerance, gradeJumps)),
      renderedAngles(actual.renderAngles), texts = actual.renderLabels)
  }

  def buildScene[T: Fractional](program: Seq[TurtleCommand[T]], expected: TurtleGraphic): Scene =
    buildScene(program, expected, 1e-7)

  def buildScene[T: Fractional](program: Seq[TurtleCommand[T]], expected: TurtleGraphic, tolerance: Double): Scene =
    buildScene(program, expected, tolerance, gradeJumps = true)

  def buildScene[T: Fractional](program: Seq[TurtleCommand[T]], expected: TurtleGraphic, tolerance: Double, gradeJumps: Boolean): Scene =
    buildScene(graphic(program), expected, tolerance, gradeJumps)

  private[turtleStitch] def buildScene(comparison: TurtleGraphicComparison): Scene =
    Scene(renderedLines(comparison.difference), renderedAngles(comparison.angles), texts = comparison.actual.renderLabels,
      template = template(comparison.expected))

  private[turtleStitch] def buildScene(actual: TurtleGraphic, expected: TurtleGraphic, tolerance: Double, gradeJumps: Boolean): Scene = {
    val comparison = TurtleGraphicComparison(actual, expected, tolerance, gradeJumps)
    buildScene(comparison)
  }

  /** Creates the JSXGraph board inside `container` and returns the board object. */
  def render[T: Fractional](container: dom.html.Div, program: Seq[TurtleCommand[T]], expected: Seq[LineToRender[T]]): Shown =
    render(container, buildScene(program, expected), "Turtle drawing")

  /** Creates the JSXGraph board using the expected graphic for both comparison and angle overlays. */
  def render[T: Fractional](container: dom.html.Div, program: Seq[TurtleCommand[T]], expected: TurtleGraphic): Shown =
    render(container, buildScene(program, expected), "Turtle drawing")

  /** A board drawn on the page and how to return it to the view it was created with. */
  final case class Shown(board: JSXGraph.Board, resetView: () => Unit)

  /** `size` is the container's, where its caller already knows it (else it is measured). */
  def render(container: dom.html.Div, scene: Scene, title: String, size: Option[PreviewTurns.Size] = None): Shown = {
    val bounds = fitToRatio(displayBounds(scene), size.fold(containerRatio(container))(ratio))
    container.classList.add("turtle-gradig-panel")

    // SVG tick labels avoid a forced HTML layout for each label on every board update. Their class lets the page show
    // them only while the board is hovered or focused; the axes' names stay visible.
    def axisOptions(name: String, labelOffset: js.Array[Int]) = js.Dynamic.literal(name = name, withLabel = true,
      label = js.Dynamic.literal(position = "rt", offset = labelOffset, display = "internal", cssClass = "turtle-axis-name",
        highlightCssClass = "turtle-axis-name"),
      ticks = js.Dynamic.literal(label = js.Dynamic.literal(display = "internal", cssClass = "turtle-axis-tick",
        highlightCssClass = "turtle-axis-tick")))

    val board = JSXGraph.board(container, js.Dynamic.literal(
      title = boardTitle(title),
      renderer = "svg", boundingbox = js.Array(bounds(0), bounds(1), bounds(2), bounds(3)), axis = true,
      defaultAxes = js.Dynamic.literal(x = axisOptions("x", js.Array(-14, 12)), y = axisOptions("y", js.Array(-16, 0))),
      // No navigation bar: a drawing has gestures and one button of its own, which resets its view (the panel's above).
      keepaspectratio = true, showCopyright = false, showNavigation = false,
      // The mouse wheel zooms and dragging the board pans, both without a modifier key (JSXGraph pans only with
      // Shift by default). Drawn objects are fixed, so a drag on them pans as well.
      zoom = js.Dynamic.literal(wheel = true, needShift = false),
      pan = js.Dynamic.literal(enabled = true, needShift = false, needTwoFingers = false)
    )).createLoadedInstance()
    try {
      draw(board, scene, bounds)
      val shown = Shown(board, () => {
        board.setBoundingBox(js.Array(bounds(0), bounds(1), bounds(2), bounds(3)), true);
        ()
      })
      // A double click returns from zooming and panning to the initial view, as the reset button does.
      container.addEventListener("dblclick", (_: dom.MouseEvent) => shown.resetView())
      shown
    } catch
      case NonFatal(error) =>
        JSXGraph.free(board)
        throw error
  }

  /** JSXGraph bounds of the scene; rejects coordinates the board cannot display. */
  private def displayBounds(scene: Scene): Array[Double] =
    val points = (scene.lines ++ scene.template).flatMap(line => List(line.start, line.end)) ++ scene.marker ++ scene.frame ++
      scene.texts.map(_.position)
    if points.exists(point => !point.x.isFinite || !point.y.isFinite) then
      throw IllegalArgumentException("The drawing contains non-finite coordinates.")
    val bounds = boundingBox(points.map(toBoard))
    if bounds.exists(!_.isFinite) || !((bounds(2) - bounds(0)).isFinite && (bounds(1) - bounds(3)).isFinite) ||
      bounds(2) <= bounds(0) || bounds(1) <= bounds(3) then
      throw IllegalArgumentException("The drawing exceeds the supported display range.")
    bounds

  /** With `keepaspectratio`, JSXGraph fits only one axis of the bounding box to the board; a drawing whose shape
    * differs from the board's (e.g. wide on a square board) is cut off and looks zoomed in. Widening the box to the
    * board's aspect ratio, around the same centre, shows the whole drawing ([[fitToRatio]]). An unmeasured board counts
    * as square.
    */
  private def ratio(size: PreviewTurns.Size): Double =
    if size.width.isFinite && size.height.isFinite && size.width > 0 && size.height > 0 then size.width / size.height else 1.0

  /** The aspect ratio of `container`, measured (which lays out the page if it changed since). */
  private def containerRatio(container: dom.html.Div): Double = {
    def dimension(name: String): Double = container.asInstanceOf[js.Dynamic].selectDynamic(name).asInstanceOf[Any] match
      case value: Double => value
      case _ => 0.0

    ratio(PreviewTurns.Size(dimension("clientWidth"), dimension("clientHeight")))
  }

  /** `bounds` (left, top, right, bottom) widened along one axis so that width / height equals `ratio`. */
  private[turtleStitch] def fitToRatio(bounds: Array[Double], ratio: Double): Array[Double] =
    val (dx, dy) = (bounds(2) - bounds(0), bounds(1) - bounds(3))
    val (centreX, centreY) = ((bounds(0) + bounds(2)) / 2, (bounds(1) + bounds(3)) / 2)
    val (width, height) = if dx / dy >= ratio then (dx, dx / ratio) else (dy * ratio, dy)
    Array(centreX - width / 2, centreY + height / 2, centreX + width / 2, centreY - height / 2)

  private val hoverLabel = js.Dynamic.literal(display = "internal", layer = Layer.Points, cssClass = "turtle-hover-label",
    highlightCssClass = "turtle-hover-label")

  /** Scene coordinates (positive y downwards) in JSXGraph's upward-positive coordinates. */
  private def toBoard(point: Point[Double]): Point[Double] = Point(point.x, -point.y)

  /** Whether the board can batch object creation; dense embroidery targets otherwise redraw the board after each object. */
  private def canSuspendUpdates(board: JSXGraph.Board): Boolean =
    val dynamic = board.asInstanceOf[js.Dynamic]
    js.typeOf(dynamic.selectDynamic("suspendUpdate")) == "function" && js.typeOf(dynamic.selectDynamic("unsuspendUpdate")) == "function"

  /** Angles with their scene index. Hundreds of repeated angle sectors obscure dense stitch patterns: there,
    * only one representative of each turn is kept.
    */
  private def visibleAngles(angles: Seq[RenderedAngle]): Seq[(RenderedAngle, Int)] =
    val angleEntries = angles.zipWithIndex
    if angleEntries.size <= 128 then angleEntries
    else angleEntries.groupBy { case (angle, _) => math.round(angle.degrees * 1e6) }
      .values.map(_.head).toList.sortBy(_._2)

  /** A sector fits both adjacent segments and stays small relative to the board's width. */
  private def sectorRadius(scene: Scene, angle: RenderedAngle, bounds: Array[Double]): Double =
    def length(line: RenderedLine): Double = math.hypot(line.end.x - line.start.x, line.end.y - line.start.y)

    math.min((bounds(2) - bounds(0)) / 18.0,
      math.min(length(scene.lines(angle.lineBefore)), length(scene.lines(angle.lineAfter))) / 4.0)

  /** Creates the scene's objects in one suspended update. Angles are filled curves: JSXGraph angle objects
    * end the suspended update and redraw the whole board for every angle.
    */
  private def draw(board: JSXGraph.Board, scene: Scene, bounds: Array[Double]): Unit =
    val canBatch = canSuspendUpdates(board)
    if canBatch then board.suspendUpdate()

    val pointObjects: Map[Point[Double], js.Dynamic] =
      scene.lines.flatMap(line => List(line.start, line.end)).distinct.map { point =>
        point -> board.create("point", js.Array(point.x, -point.y), js.Dynamic.literal(
          name = "", fixed = true, showInfobox = false, label = hoverLabel, layer = Layer.Points,
          cssClass = "turtle-point", highlightCssClass = "turtle-point is-emphasized"))
      }.toMap

    // The template lies beneath everything and takes no part in hovering.
    scene.template.foreach { line =>
      board.create("segment", js.Array(js.Array(line.start.x, -line.start.y), js.Array(line.end.x, -line.end.y)), js.Dynamic.literal(
        cssClass = "turtle-line turtle-line--template", highlightCssClass = "turtle-line turtle-line--template", fixed = true,
        layer = Layer.Template, withLabel = false, point1 = js.Dynamic.literal(visible = false), point2 = js.Dynamic.literal(visible = false)))
    }

    val segments: Map[Int, js.Dynamic] = scene.lines.zipWithIndex.map { (line, index) =>
      val classes = lineClasses(line)
      index -> board.create("segment", js.Array(pointObjects(line.start), pointObjects(line.end)), js.Dynamic.literal(
        cssClass = classes, highlightCssClass = classes, fixed = true, layer = layer(line)))
    }.toMap

    val sectors: Map[Int, (js.Dynamic, AngleSector, Double)] = visibleAngles(scene.angles).map { case (angle, index) =>
      val radius = sectorRadius(scene, angle, bounds)
      val sector = angleSector(scene, angle, radius)
      val outline = sectorOutline(toBoard(angle.vertex), sector, radius)
      index -> (board.create("curve", js.Array(outline.map(_.x).toJSArray, outline.map(_.y).toJSArray), js.Dynamic.literal(
        // Hovering anywhere inside the sector, not only on its outline.
        cssClass = "turtle-angle", highlightCssClass = "turtle-angle", fixed = true, withLabel = false, hasInnerPoints = true,
        layer = Layer.Angles)), sector, radius)
    }.toMap

    for (position <- scene.marker; heading <- scene.heading) {
      val arrow = headingArrow(toBoard(position), heading, (bounds(2) - bounds(0)) / 12.0)
      board.create("segment", js.Array(js.Array(arrow.shaft._1.x, arrow.shaft._1.y), js.Array(arrow.shaft._2.x, arrow.shaft._2.y)),
        js.Dynamic.literal(fixed = true, withLabel = false, cssClass = "turtle-heading", highlightCssClass = "turtle-heading",
          layer = Layer.Heading, point1 = js.Dynamic.literal(visible = false), point2 = js.Dynamic.literal(visible = false)))
      board.create("curve", js.Array(arrow.head.map(_.x).toJSArray, arrow.head.map(_.y).toJSArray), js.Dynamic.literal(
        fixed = true, withLabel = false, cssClass = "turtle-heading-head", highlightCssClass = "turtle-heading-head",
        layer = Layer.Heading))
    }

    scene.marker.foreach { position =>
      board.create("point", js.Array(position.x, -position.y), js.Dynamic.literal(
        name = "", fixed = true, showInfobox = false, withLabel = false, size = 5, layer = Layer.Marker,
        cssClass = "turtle-marker", highlightCssClass = "turtle-marker"))
    }

    scene.texts.foreach { text =>
      board.create("text", js.Array(text.position.x, -text.position.y, text.text), js.Dynamic.literal(
        fixed = true, layer = Layer.Texts, cssClass = "turtle-text", highlightCssClass = "turtle-text"))
    }

    def angleLabel(index: Int, sector: AngleSector, radius: Double, classes: String): js.Dynamic = {
      val position = sectorLabelPosition(toBoard(scene.angles(index).vertex), sector, radius)
      board.create("text", js.Array(position.x, position.y, s"${format(sector.degrees)}°"),
        js.Dynamic.literal(fixed = true, display = "internal", anchorX = "middle", anchorY = "middle", layer = Layer.AngleLabels,
          cssClass = classes, highlightCssClass = classes))
    }

    // An angle is emphasized while it or one of its lines is hovered and near while the pointer is close to its
    // degrees; either labels it. Measuring many text labels while drawing is costly, so labels appear when first needed.
    val labels = Var(Map.empty[Int, js.Dynamic])
    val emphasizedAngles = Var(Set.empty[Int])
    val nearAngles = Var(Set.empty[Int])
    val nearPoint = Var(Option.empty[Point[Double]])

    def angleClasses(base: String, index: Int): String =
      base + (if emphasizedAngles.now()(index) then " is-emphasized" else "") + (if nearAngles.now()(index) then " is-near" else "")

    def showAngle(index: Int): Unit = sectors.get(index).foreach { (curve, sector, radius) =>
      val sectorClasses = angleClasses("turtle-angle", index)
      curve.setAttribute(js.Dynamic.literal(cssClass = sectorClasses, highlightCssClass = sectorClasses))
      val labelClasses = angleClasses("turtle-angle-label", index)
      labels.now().get(index) match {
        case Some(label) => label.setAttribute(js.Dynamic.literal(cssClass = labelClasses, highlightCssClass = labelClasses))
        case None if emphasizedAngles.now()(index) || nearAngles.now()(index) =>
          labels.update(_.updated(index, angleLabel(index, sector, radius, labelClasses)))
        case None => ()
      }
    }

    def hoverAngle(index: Int, active: Boolean): Unit = {
      emphasizedAngles.update(angles => if active then angles + index else angles - index)
      showAngle(index)
    }

    def hoverLine(index: Int, active: Boolean): Unit =
      scene.angles.zipWithIndex.filter((angle, _) => angle.lineBefore == index || angle.lineAfter == index)
        .foreach((_, angleIndex) => hoverAngle(angleIndex, active))

    def showPoint(point: Point[Double], near: Boolean): Unit = pointObjects.get(point).foreach(_.setAttribute(js.Dynamic.literal(
      name = if near then coordinateLabel(point) else "", cssClass = if near then "turtle-point is-near" else "turtle-point")))

    val labelPositions: Map[Int, Point[Double]] = sectors.map { case (index, (_, sector, radius)) =>
      index -> sectorLabelPosition(toBoard(scene.angles(index).vertex), sector, radius)
    }
    val boardPoints: Map[Point[Double], Point[Double]] = pointObjects.keys.map(point => point -> toBoard(point)).toMap

    /** Labels the angles and the one point within reach of `pointer` (board coordinates), none without a pointer. */
    def pointerAt(pointer: Option[Point[Double]], reach: Double): Unit = {
      val angles = pointer.fold(Set.empty[Int])(at => nearby(labelPositions, at, reach).toSet)
      val point = pointer.flatMap(at => nearby(boardPoints, at, reach).headOption)
      val changedAngles = (angles diff nearAngles.now()) ++ (nearAngles.now() diff angles)
      val previousPoint = nearPoint.now()
      if changedAngles.nonEmpty || point != previousPoint then {
        nearAngles.set(angles)
        nearPoint.set(point)
        changedAngles.foreach(showAngle)
        if point != previousPoint then {
          previousPoint.foreach(showPoint(_, near = false))
          point.foreach(showPoint(_, near = true))
        }
        board.update()
      }
    }

    board.containerObj.addEventListener("pointermove", (event: dom.PointerEvent) => {
      val at = board.getUsrCoordsOfMouse(event)
      pointerAt(Some(Point(at(0), at(1))), NearPointerPixels / board.unitX)
    })
    board.containerObj.addEventListener("pointerleave", (_: dom.PointerEvent) => pointerAt(None, 0))

    segments.foreach { (index, segment) =>
      segment.on("over", (_: js.Any) => {
        hoverLine(index, active = true);
        board.update()
      })
      segment.on("out", (_: js.Any) => {
        hoverLine(index, active = false);
        board.update()
      })
    }
    sectors.foreach { case (index, (curve, _, _)) =>
      curve.on("over", (_: js.Any) => {
        hoverAngle(index, active = true);
        board.update()
      })
      curve.on("out", (_: js.Any) => {
        hoverAngle(index, active = false);
        board.update()
      })
    }

    if canBatch then board.unsuspendUpdate() else board.update()

  /** Closed outline of an angle sector in JSXGraph coordinates: vertex, arc from `first` to `last`, vertex. */
  private[turtleStitch] def sectorOutline(vertex: Point[Double], sector: AngleSector, radius: Double): List[Point[Double]] =
    val start = math.atan2(sector.first.y - vertex.y, sector.first.x - vertex.x)
    val sweep = math.toRadians(sector.degrees)
    val steps = math.max(8, math.ceil(sector.degrees / 5.0).toInt)
    val arc = (0 to steps).map { step =>
      val angle = start + sweep * step / steps
      Point(vertex.x + radius * math.cos(angle), vertex.y + radius * math.sin(angle))
    }.toList
    vertex :: arc ::: List(vertex)

  /** The angle's label sits outside its arc, on the sector's bisector. */
  private[turtleStitch] def sectorLabelPosition(vertex: Point[Double], sector: AngleSector, radius: Double): Point[Double] =
    val middle = math.atan2(sector.first.y - vertex.y, sector.first.x - vertex.x) + math.toRadians(sector.degrees) / 2
    Point(vertex.x + 1.6 * radius * math.cos(middle), vertex.y + 1.6 * radius * math.sin(middle))

  /** CSS classes of a rendered segment: its result and, for pen-up travel, the dashed jump style. */
  private[htmlRenderer] def lineClasses(line: RenderedLine): String =
    val resultClass = line.result match
      case LineResult.Correct => "turtle-line--correct"
      case LineResult.Unexpected => "turtle-line--unexpected"
      case LineResult.Duplicate => "turtle-line--duplicate"
      case LineResult.Missing => "turtle-line--missing"
      case LineResult.Neutral => "turtle-line--neutral"
      case LineResult.Current => "turtle-line--current"
      case LineResult.Upcoming => "turtle-line--upcoming"
    s"turtle-line $resultClass" + (if line.jump then " turtle-line--jump" else "")

  /** How close to the pointer, in pixels, an angle's degrees or a point are labelled. */
  private val NearPointerPixels = 30.0

  /** The keys of `positions` within `reach` of `pointer`, nearest first. */
  private[turtleStitch] def nearby[K](positions: Map[K, Point[Double]], pointer: Point[Double], reach: Double): Seq[K] =
    positions.toSeq.map((key, position) => key -> math.hypot(position.x - pointer.x, position.y - pointer.y))
      .filter(_._2 <= reach).sortBy(_._2).map(_._1)

  /** A scene point's coordinates as the board's axes show them (positive y upwards). */
  private[turtleStitch] def coordinateLabel(point: Point[Double]): String =
    val shown = toBoard(point)
    s"(${format(shown.x)}, ${format(shown.y)})"

  private def format(value: Double): String =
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
