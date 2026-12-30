package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import com.raquo.airstream.state.Var
import com.raquo.laminar.api.L
import it.evadid.core.datastructures.geometry.Point
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.TurtleJsxGraphRenderer.*
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene.*
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{LineMatching, ShapeComparison}
import it.evadid.vm.execution.turtle.TurtleGraphic
import org.scalajs.dom
import scala.collection.mutable.ListBuffer
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js
import it.evadid.homepage.webElements.editor.code.EditorDomSuite

class TurtleJsxGraphRendererGeometrySpec extends EditorDomSuite:
  /** Pen-up travel and repetitions count. */
  private val strict: LineMatching.Exact = LineMatching.Exact(travel = true, repeats = true)

  private given ExecutionContext = ExecutionContext.global

  override protected def jsdomGlobals: List[String] = super.jsdomGlobals :+ "Event"

  private def cmd(name: String, args: Double*): TurtleCommand[Double] = TurtleCommand.fromText(name, args.toList)

  private def point(actual: Point[Double], x: Double, y: Double): Unit =
    assertEqualsDouble(actual.x, x, 1e-7)
    assertEqualsDouble(actual.y, y, 1e-7)

  /** The reset button's label; its words are the language map's, which this spec does not load. */
  private val reset = L.Val("Reset view")

  // Record every JSXGraph object and execute the actual renderer's hover callbacks.
  private class Graph(batchUpdates: Boolean = false):
    class Obj(val kind: String, val parents: js.Array[js.Dynamic], val attrs: js.Dynamic):
      val events = scala.collection.mutable.Map.empty[String, js.Function1[js.Any, Unit]]
      val value: js.Dynamic = js.Dynamic.literal(
        on = ((event: String, callback: js.Function1[js.Any, Unit]) => events(event) = callback): js.Function2[String, js.Function1[js.Any, Unit], Unit],
        setAttribute = ((next: js.Dynamic) => js.Object.keys(next.asInstanceOf[js.Object]).foreach(key => attrs.updateDynamic(key)(next.selectDynamic(key)))): js.Function1[js.Dynamic, Unit]
      )

      def fire(event: String): Unit = events(event)(js.undefined)

    val objects = ListBuffer.empty[Obj]
    var bounds = js.Array[Double]()
    var renderer = ""
    var containerClass = ""
    var title = ""
    var rejectCreation = false
    val initialized = ListBuffer.empty[(dom.html.Div, js.Dynamic)]
    val freed = ListBuffer.empty[js.Dynamic]
    val updateCalls = ListBuffer.empty[(String, Int)]
    val containerListeners = ListBuffer.empty[(String, js.Function1[js.Any, Any])]
    val boundingBoxes = ListBuffer.empty[(js.Array[Double], Boolean)]

    private def board(): js.Dynamic =
      val created = js.Dynamic.literal(
        create = ((kind: String, parents: js.Array[js.Dynamic], attrs: js.Dynamic) => {
          if rejectCreation then throw IllegalStateException("renderer unavailable")
          val obj = new Obj(kind, parents, attrs)
          objects += obj
          obj.value
        }): js.Function3[String, js.Array[js.Dynamic], js.Dynamic, js.Dynamic],
        update = (() => {
          updateCalls += (("update", objects.size));
          ()
        }): js.Function0[Unit],
        setBoundingBox = ((box: js.Array[Double], keep: Boolean) => boundingBoxes += ((box, keep))): js.Function2[js.Array[Double], Boolean, Any]
      )
      if batchUpdates then
        created.updateDynamic("suspendUpdate")((() => {
          updateCalls += (("suspend", objects.size));
          ()
        }): js.Function0[Unit])
        created.updateDynamic("unsuspendUpdate")((() => {
          updateCalls += (("resume", objects.size));
          ()
        }): js.Function0[Unit])
      created

    def withLibrary[A](test: => A): A =
      val previous = js.Dynamic.global.globalThis.selectDynamic("JXG")
      js.Dynamic.global.globalThis.updateDynamic("JXG")(js.Dynamic.literal(JSXGraph = js.Dynamic.literal(
        initBoard = ((container: dom.html.Div, attrs: js.Dynamic) => {
          bounds = attrs.boundingbox.asInstanceOf[js.Array[Double]]
          renderer = attrs.renderer.asInstanceOf[String]
          title = attrs.title.asInstanceOf[String]
          val created = board()
          // The pointer's board coordinates are the event's x and y, one pixel per unit.
          created.updateDynamic("containerObj")(container)
          created.updateDynamic("unitX")(1.0)
          created.updateDynamic("getUsrCoordsOfMouse")(((event: js.Dynamic) => js.Array(event.x, event.y)): js.Function1[js.Dynamic, js.Array[js.Dynamic]])
          initialized += ((container, created))
          created
        }): js.Function2[dom.html.Div, js.Dynamic, js.Dynamic],
        freeBoard = ((board: js.Dynamic) => freed += board): js.Function1[js.Dynamic, Unit]
      )))
      try test
      finally js.Dynamic.global.globalThis.updateDynamic("JXG")(previous)

    private def container(): dom.html.Div = js.Dynamic.literal(id = "test-board", classList = js.Dynamic.literal(
      add = ((value: String) => containerClass = value): js.Function1[String, Unit]
    ), addEventListener = ((kind: String, listener: js.Function1[js.Any, Any]) => containerListeners += ((kind, listener))): js.Function2[String, js.Function1[js.Any, Any], Any]
    ).asInstanceOf[dom.html.Div]

    def render(program: List[TurtleCommand[Double]], expected: List[LineToRender[Double]] = Nil, graphic: Option[TurtleGraphic] = None): Unit =
      withLibrary {
        TurtleJsxGraphRenderer.board(container(), graphic.fold(buildScene(program, expected, strict))(buildScene(program, _, ShapeComparison(strict))), "Turtle drawing")
      }

    def renderScene(scene: TurtleScene, label: String): Either[String, Shown] =
      withLibrary {
        TurtleJsxGraphRenderer.board(container(), scene, label)
      }

    def ofKind(kind: String): List[Obj] = objects.filter(_.kind == kind).toList

    def parent(obj: Obj, index: Int): Obj = objects.find(_.value == obj.parents(index)).get

    def coords(obj: Obj): Point[Double] = Point(obj.parents(0).asInstanceOf[Double], obj.parents(1).asInstanceOf[Double])

    /** A sector curve's vertex, first and last arc points: it starts and ends at the vertex. */
    def sector(curve: Obj): (Point[Double], Point[Double], Point[Double]) =
      val xs = curve.parents(0).asInstanceOf[js.Array[Double]]
      val ys = curve.parents(1).asInstanceOf[js.Array[Double]]
      assertEquals((xs.head, ys.head), (xs.last, ys.last))
      (Point(xs.head, ys.head), Point(xs(1), ys(1)), Point(xs(xs.length - 2), ys(ys.length - 2)))

    def radius(curve: Obj): Double =
      val (vertex, first, _) = sector(curve)
      math.hypot(first.x - vertex.x, first.y - vertex.y)

    /** The label of an angle, if it was created: its degrees and whether it is emphasized. */
    def angleLabel: Option[(String, Boolean)] = ofKind("text").headOption.map(text =>
      (text.parents(2).asInstanceOf[String], text.attrs.cssClass.asInstanceOf[String].split(" ").contains("is-emphasized")))

    /** The drawn lines, without the template band lying under them. */
    def lines: List[Obj] = ofKind("segment").filterNot(_.attrs.cssClass.asInstanceOf[String].split(" ").contains("turtle-line--template"))

  /** Runs `test` with `graph`'s JSXGraph stand-in and a host element in the document. */

  /** Runs `test` on a mounted host while `graph` stands in for JSXGraph, until the future it returns completes. */
  private def withHost[A](graph: Graph)(test: dom.Element => Future[A]): Future[A] = {
    val previous = js.Dynamic.global.globalThis.selectDynamic("JXG")
    val library = graph.withLibrary(js.Dynamic.global.globalThis.selectDynamic("JXG"))
    js.Dynamic.global.globalThis.updateDynamic("JXG")(library)
    val host = dom.document.createElement("div")
    dom.document.body.appendChild(host)
    Future.delegate(test(host)).andThen { _ =>
      host.remove()
      js.Dynamic.global.globalThis.updateDynamic("JXG")(previous)
    }
  }

  /** Waits until mounted boards had their turns to draw ([[it.evadid.homepage.webElements.basic.PreviewTurns]]). */
  private def drawn(): Future[Unit] = {
    val waited = Promise[Unit]()
    js.timers.setTimeout(50)(waited.success(()))
    waited.future
  }

  /** A learner turns to the drawings in `host`, as the pointer entering them does: their boards are built. */
  private def turnTo(host: dom.Element): Unit =
    host.querySelectorAll(".turtle-gradig-panel").foreach(_.dispatchEvent(new dom.Event("pointerenter")))

  test("a double click on the board and its reset button return it to its initial view") {
    val graph = new Graph
    graph.renderScene(TurtleScene(List(RenderedLine(Point(0.0, 0.0), Point(10.0, 0.0), LineResult.Neutral, false)), Nil), "Turtle")
    val initial = graph.bounds.toList
    val doubleClicks = graph.containerListeners.collect { case ("dblclick", listener) => listener }
    assertEquals(doubleClicks.size, 1)
    doubleClicks.head(js.undefined)
    assertEquals(graph.boundingBoxes.map((box, keep) => (box.toList, keep)).toList, List((initial, true)))

    val mountedGraph = new Graph
    withHost(mountedGraph) { host =>
      val scene = TurtleScene(List(RenderedLine(Point(0.0, 0.0), Point(10.0, 0.0), LineResult.Neutral, false)), Nil)
      val mounted = L.render(host, TurtleJsxGraphRenderer.render(scene, "Turtle", reset))
      drawn().map { _ =>
        turnTo(host)
        try
          host.querySelector("button[aria-label='Reset view']").asInstanceOf[dom.html.Button].click()
          assertEquals(mountedGraph.boundingBoxes.map((box, keep) => (box.toList, keep)).toList, List((mountedGraph.bounds.toList, true)))
        finally mounted.unmount()
      }
    }
  }

  test("scene renderer preserves neutral lines and uses a nonempty accessible title; a new title keeps the board") {
    val graph = new Graph
    val scene = TurtleScene(List(RenderedLine(Point(0.0, 0.0), Point(10.0, 0.0), LineResult.Neutral, false)), Nil)
    graph.renderScene(scene, "square(25): your drawing")
    assertEquals(graph.title, "square(25): your drawing")
    assertEquals(graph.lines.head.attrs.cssClass.asInstanceOf[String], "turtle-line turtle-line--neutral")
    graph.renderScene(TurtleScene(Nil, Nil), "  ")
    assert(graph.title.trim.nonEmpty, "a blank caption falls back to a default title")

    // A title in another language (the user switched it) relabels the board instead of building a new one.
    val relabelled = new Graph
    withHost(relabelled) { host =>
      val title = Var("Zielfigur")
      val mounted = L.render(host, TurtleJsxGraphRenderer.render(scene, title.signal, reset))
      drawn().map { _ =>
        turnTo(host)
        try
          assertEquals(relabelled.title, "Zielfigur")
          title.set("Target shape")
          assertEquals(relabelled.initialized.size, 1)
          assertEquals(relabelled.freed.toList, Nil)
          assertEquals(host.querySelector(".turtle-gradig-panel").getAttribute("aria-label"), "Target shape")
        finally mounted.unmount()
      }
    }
  }

  test("heading arrows point along the turtle's heading") {
    for (heading, (dx, dy)) <- List(0.0 -> (1.0, 0.0), 90.0 -> (0.0, 1.0), 180.0 -> (-1.0, 0.0), 270.0 -> (0.0, -1.0)) do
      val arrow = headingArrow(Point(1.0, 2.0), heading, 10.0)
      point(arrow.head.head, 1.0 + 10.0 * dx, 2.0 + 10.0 * dy)
      assertEquals(arrow.head.head, arrow.head.last, "closed head")
      point(arrow.shaft._1, 1.0, 2.0)
  }

  test("every object has its layer: the current step above the other lines, the turtle and its heading on top") {
    val graph = new Graph

    def line(x: Double, result: LineResult, jump: Boolean = false) = RenderedLine(Point(x, 0.0), Point(x + 10.0, 0.0), result, jump)

    val current = List(line(0, LineResult.Current), line(10, LineResult.Current, jump = true))
    val others = List(line(20, LineResult.Neutral), line(30, LineResult.Neutral, jump = true), line(40, LineResult.Correct),
      line(50, LineResult.Unexpected), line(60, LineResult.Duplicate), line(70, LineResult.Missing), line(80, LineResult.Upcoming))
    // The current step comes first, so its strokes would lie beneath the others if creation decided.
    val scene = TurtleScene(current ++ others, Seq(RenderedAngle(Point(10.0, 0.0), 0.0, 90.0, 0, 1)), marker = Some(Point(20.0, 0.0)),
      texts = Seq(TurtleGraphic.Label(Point(0.0, 0.0), "Start")), heading = Some(0.0), template = Seq(line(0, LineResult.Neutral)))
    graph.renderScene(scene, "Turtle steps")

    def layerOf(obj: graph.Obj): Int = obj.attrs.layer.asInstanceOf[Int]

    def withClass(name: String): List[Int] =
      graph.objects.toList.filter(_.attrs.cssClass.asInstanceOf[String].split(" ").contains(name)).map(layerOf)

    // The heading arrow's shaft is a segment too, but no line of the drawing.
    val drawn = graph.lines.filter(_.attrs.cssClass.asInstanceOf[String].split(" ").contains("turtle-line"))
    val (currentLines, otherLines) = drawn.partition(_.attrs.cssClass.asInstanceOf[String].contains("turtle-line--current"))
    assertEquals((currentLines.size, otherLines.size), (2, 7))
    assert(currentLines.map(layerOf).min > otherLines.map(layerOf).max, "the current step above every other line")
    val lineLayers = drawn.map(layerOf)
    assert(withClass("turtle-line--template").forall(_ < withClass("turtle-angle").min))
    assert(withClass("turtle-angle").forall(_ < lineLayers.min), "angles beneath the lines")
    assert(withClass("turtle-point").forall(_ > lineLayers.max), "points near the pointer above the lines")
    val heading = withClass("turtle-heading") ++ withClass("turtle-heading-head")
    assertEquals(heading.size, 2)
    assert(heading.forall(_ > (lineLayers ++ withClass("turtle-point") ++ withClass("turtle-text")).max), "the heading arrow above the drawing")
    assert(withClass("turtle-marker").forall(_ > heading.max), "the turtle above its heading arrow")
    assert((graph.objects.map(layerOf) :+ 0).max <= 19, "JSXGraph has 20 layers")
  }

  test("texts the turtle wrote are shown where it wrote them") {
    val graph = new Graph
    val written = buildScene(Seq(TurtleCommand.Forward(10.0), TurtleCommand.Write[Double]("Ende")), Nil, strict)
    graph.renderScene(written, "Your drawing")
    assertEquals(graph.ofKind("text").map(text => (graph.coords(text), text.parents(2).asInstanceOf[String])), List((Point(10.0, 0.0), "Ende")))
  }

  test("drawings show as images at once and build their own boards when turned to, in distinct containers freed on unmount") {
    val graph = new Graph
    withHost(graph) { host =>
      val mounted = L.render(host, L.div(
        TurtleJsxGraphRenderer.render(TurtleScene(Nil, Nil), "Target", reset),
        TurtleJsxGraphRenderer.render(TurtleScene(Nil, Nil), "Your drawing", reset)
      ))
      drawn().map { _ =>
        try
          val panels = host.querySelectorAll(".turtle-gradig-panel")
          assertEquals((0 until panels.length).map(panels(_).querySelectorAll("svg").length).toList, List(1, 1))
          assertEquals(graph.initialized.size, 0, "no board before a learner turns to a drawing")
          panels(0).dispatchEvent(new dom.Event("pointerenter"))
          assertEquals(graph.initialized.map(_._1).toList, List(panels(0)))
          panels(1).dispatchEvent(new dom.Event("focusin", js.Dynamic.literal(bubbles = true).asInstanceOf[dom.EventInit]))
          panels(0).dispatchEvent(new dom.Event("pointerenter"))
          assertEquals(graph.initialized.size, 2, "focus turns to a drawing too; a board is built once")
          assert(graph.initialized.head._1 ne graph.initialized.last._1)
          assert(graph.initialized.head._2 != graph.initialized.last._2)
          assertEquals(graph.freed.toList, Nil)
        finally mounted.unmount()
        assertEquals(graph.freed.toSet, graph.initialized.map(_._2).toSet)
        assertEquals(graph.freed.size, 2)
      }
    }
  }

  test("replacing and remounting a scene frees each concrete board once") {
    val graph = new Graph
    withHost(graph) { host =>
      import L.*
      val shown = Var(true)
      val scene = TurtleJsxGraphRenderer.render(TurtleScene(Nil, Nil), "Target", reset)
      val mounted = L.render(host, div(child.maybe <-- shown.signal.map(value => Option.when(value)(scene))))
      val remounted = for {
        _ <- drawn()
        _ = turnTo(host)
        _ = assertEquals(graph.initialized.size, 1)
        _ = shown.set(false)
        _ = assertEquals(graph.freed.toList, List(graph.initialized.head._2))
        _ = shown.set(false)
        _ = assertEquals(graph.freed.size, 1)
        _ = shown.set(true)
        _ <- drawn()
        _ = turnTo(host)
      } yield assertEquals(graph.initialized.size, 2)
      remounted.andThen(_ => mounted.unmount()).map(_ => assertEquals(graph.freed.toList, graph.initialized.map(_._2).toList))
    }
  }

  test("a changing scene replaces the panel, shown as an image until turned to, then on a fresh board in its default view; equal scenes are kept") {
    val graph = new Graph(batchUpdates = true)
    withHost(graph) { host =>
      import L.*
      val commands = Var(List(cmd("forward", 10), cmd("right", 90), cmd("forward", 10)))
      val expected = TurtleGraphic.TurtleGraphicProgram(commands.now())
      val mounted = L.render(host, div(TurtleJsxGraphRenderer.render(commands.signal.map(buildScene(_, expected, ShapeComparison(LineMatching.Exact(repeats = true)))), "Turtle drawing", reset)))
      val replaced = for {
        _ <- drawn()
        _ = turnTo(host)
        _ = assertEquals(graph.initialized.size, 1)
        firstPanel = host.querySelector(".turtle-gradig-panel")
        _ = commands.set(List(cmd("forward", 5)))
        _ <- drawn()
      } yield {
        assertEquals(graph.initialized.size, 1, "the new scene shows as an image")
        turnTo(host)
        assertEquals(graph.initialized.size, 2, "a new board, initialized with the new scene's bounds")
        assertEquals(graph.freed.toList, graph.initialized.take(1).map(_._2).toList, "the previous board is released")
        assert(!(host.querySelector(".turtle-gradig-panel") eq firstPanel), "the whole panel is replaced")
        assertEquals(host.querySelectorAll(".turtle-gradig-panel").length, 1)
        commands.set(List(cmd("forward", 5)))
        assertEquals(graph.initialized.size, 2, "an equal scene keeps its panel")
      }
      replaced.andThen(_ => mounted.unmount()).map(_ => assertEquals(graph.freed.toList, graph.initialized.map(_._2).toList))
    }
  }

  test("a failed scene mount releases its partially created board") {
    val graph = new Graph
    graph.rejectCreation = true
    withHost(graph) { host =>
      val scene = TurtleScene(List(RenderedLine(Point(0.0, 0.0), Point(10.0, 0.0), LineResult.Neutral, false)), Nil)
      val mounted = L.render(host, TurtleJsxGraphRenderer.render(scene, "Target", reset))
      drawn().map { _ =>
        turnTo(host)
        try
          assert(host.textContent.contains("drawing preview is unavailable"))
          assertEquals(graph.freed.toList, graph.initialized.map(_._2).toList)
        finally mounted.unmount()
        assertEquals(graph.freed.size, 1)
      }
    }
  }

  test("nonfinite coordinates and overflowing bounds never initialize a board") {
    for (start, end) <- List(
      Point(0.0, 0.0) -> Point(Double.NaN, 1.0),
      Point(0.0, 0.0) -> Point(Double.PositiveInfinity, 1.0),
      Point(-Double.MaxValue, 0.0) -> Point(Double.MaxValue, 1.0),
      Point(Double.MaxValue, 0.0) -> Point(Double.MaxValue, 1.0)
    ) do
      val graph = new Graph
      val scene = TurtleScene(List(RenderedLine(start, end, LineResult.Neutral, false)), Nil)
      assert(graph.renderScene(scene, "Your drawing").isLeft)
      assertEquals(graph.initialized.size, 0)
  }

  test("invalid display bounds produce a warning rather than a mounted board") {
    val graph = new Graph
    withHost(graph) { host =>
      val scene = TurtleScene(List(RenderedLine(Point(0.0, 0.0), Point(Double.NaN, 0.0), LineResult.Neutral, false)), Nil)
      val mounted = L.render(host, TurtleJsxGraphRenderer.render(scene, "Your drawing", reset))
      drawn().map { _ =>
        turnTo(host)
        try
          assert(host.textContent.contains("outside the supported display range"))
          assertEquals(graph.initialized.size, 0)
        finally mounted.unmount()
        assertEquals(graph.freed.size, 0)
      }
    }
  }

  // Two headings, both turn directions, negative, reflex and near-right angles; the pen alternates between cases.
  for
    (heading, headingIndex) <- List(0.0, 90.0).zipWithIndex
    turn <- List("left", "right")
    (degrees, degreesIndex) <- List(-30.0, 89.5, 90.0, 90.5, 270.0).zipWithIndex
    penUp = (headingIndex + degreesIndex) % 2 == 1
  do
    test(s"all object coordinates: heading=$heading $turn($degrees) penUp=$penUp, before/during/after hover") {
      val radians = Math.toRadians(heading)
      val signed = if turn == "left" then degrees else -degrees
      val after = Math.toRadians(heading + signed)
      val vertex = Point(100 * math.cos(radians), -100 * math.sin(radians))
      val end = Point(vertex.x + 80 * math.cos(after), vertex.y - 80 * math.sin(after))
      val program = List(cmd("setheading", heading)) ++ (if penUp then List(cmd("penup")) else Nil) ++
        List(cmd("forward", 100), cmd(turn, degrees), cmd("forward", 80))
      val expected = List(LineToRender(Point(0.0, 0.0), vertex, jump = penUp), LineToRender(vertex, end, jump = penUp))
      val scene = buildScene(program, expected, strict)
      assertEquals(scene.lines.size, 2)
      scene.lines.zip(expected).foreach { (line, target) =>
        point(line.start, target.start.x, target.start.y)
        point(line.end, target.end.x, target.end.y)
        assertEquals(line.jump, penUp)
        assertEquals(line.result, LineResult.Correct)
      }
      assertEquals(scene.angles.size, 1)
      val angle = scene.angles.head
      point(angle.vertex, vertex.x, vertex.y)
      assertEquals(angle.fromHeading, heading)
      assertEquals(angle.degrees, signed)
      assertEquals((angle.lineBefore, angle.lineAfter), (0, 1))
      val graph = new Graph
      graph.render(program, expected)
      assertEquals(graph.renderer, "svg")
      assertEquals(graph.containerClass, "turtle-gradig-panel")
      val segments = graph.lines
      val arc = graph.ofKind("curve").head
      val radius = graph.radius(arc)
      assert(radius > 0 && radius <= 20)
      assert(arc.attrs.hasInnerPoints.asInstanceOf[Boolean], "the whole sector reacts to hovering")
      // The incoming ray points back toward the previous endpoint. Use the
      // effective signed turn to choose the smaller angle between the lines.
      val effectiveTurn = ((signed + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
      val firstHeading = if effectiveTurn > 0 then after else radians + math.Pi
      val lastHeading = if effectiveTurn > 0 then radians + math.Pi else after
      val cornerDegrees = math.abs(180.0 - math.abs(signed) % 360.0)

      def verifyCoordinates(): Unit =
        segments.zip(expected).foreach { (segment, line) =>
          point(graph.coords(graph.parent(segment, 0)), line.start.x, -line.start.y)
          point(graph.coords(graph.parent(segment, 1)), line.end.x, -line.end.y)
          val classes = segment.attrs.cssClass.asInstanceOf[String].split(" ").toSet
          assertEquals(classes.contains("turtle-line--jump"), penUp)
          assert(classes.contains("turtle-line--correct"))
        }
        val (center, first, last) = graph.sector(arc)
        point(first, vertex.x + radius * math.cos(firstHeading), -vertex.y + radius * math.sin(firstHeading))
        point(center, vertex.x, -vertex.y)
        point(last, vertex.x + radius * math.cos(lastHeading), -vertex.y + radius * math.sin(lastHeading))
        graph.ofKind("point").foreach { p =>
          val xy = graph.coords(p)
          assert(xy.x >= graph.bounds(0) && xy.x <= graph.bounds(2))
          assert(xy.y <= graph.bounds(1) && xy.y >= graph.bounds(3))
        }

      verifyCoordinates()
      assertEquals(graph.angleLabel, None, "an angle's label appears when first needed")
      (segments :+ arc).foreach { obj =>
        obj.fire("over")
        assertEquals(arc.attrs.cssClass.asInstanceOf[String], "turtle-angle is-emphasized")
        assertEquals(graph.angleLabel, Some((s"${cornerDegrees.toString.stripSuffix(".0")}°", true)))
        verifyCoordinates()
        obj.fire("out")
        assertEquals(arc.attrs.cssClass.asInstanceOf[String], "turtle-angle")
        assertEquals(graph.angleLabel.map(_._2), Some(false))
        verifyCoordinates()
      }
      assertEquals(graph.ofKind("text").size, 1, "one label per angle is reused")
    }

  test("each line is classified by its result against the expected drawing") {
    val graph = new Graph
    val actual = List(cmd("forward", 10), cmd("right", 30), cmd("forward", 10))
    val expected = TurtleGraphic.TurtleGraphicProgram(List(cmd("forward", 10), cmd("left", 90), cmd("forward", 10)))
    graph.render(actual, graphic = Some(expected))
    // Lines are created in drawing layers, so only which results occur is checked here.
    assertEquals(graph.lines.map(_.attrs.cssClass.asInstanceOf[String]).toSet, Set(
      "turtle-line turtle-line--correct", "turtle-line turtle-line--unexpected", "turtle-line turtle-line--missing"
    ))
  }

  test("the point and the angles near the pointer are labelled, a point with its coordinates as the axes show them") {
    val graph = new Graph
    graph.render(List(cmd("setheading", 0), cmd("forward", 100), cmd("right", 90), cmd("forward", 100)))

    def listener(kind: String) = graph.containerListeners.collect { case (`kind`, callback) => callback }.last

    def pointName(x: Double, y: Double): String =
      graph.ofKind("point").find(p => math.hypot(graph.coords(p).x - x, graph.coords(p).y - y) < 1e-7).get.attrs.name.asInstanceOf[String]

    def nearLabels: List[String] = graph.ofKind("text").filter(_.attrs.cssClass.asInstanceOf[String].split(" ").contains("is-near"))
      .map(_.parents(2).asInstanceOf[String])

    // The turn's corner lies at (100, 0); the line after it ends below, at (100, -100) on the board.
    listener("pointermove")(js.Dynamic.literal(x = 98.0, y = -96.0))
    assertEquals(pointName(100, -100), "(100, -100)")
    assertEquals(pointName(100, 0), "")
    assertEquals(nearLabels, Nil)
    listener("pointermove")(js.Dynamic.literal(x = 90.0, y = -10.0))
    assertEquals((pointName(100, 0), pointName(100, -100)), ("(100, 0)", ""))
    assertEquals(nearLabels, List("90°"))
    listener("pointerleave")(js.Dynamic.literal())
    assertEquals((pointName(100, 0), nearLabels), ("", Nil))
  }

  test("absolute movement uses the pen state and breaks pending angles") {
    for penUp <- List(false, true) do
      val program = (if penUp then List(cmd("penup")) else Nil) ++ List(cmd("forward", 10), cmd("left", 45), cmd("goto", 20, 30), cmd("setx", 40), cmd("sety", 50), cmd("home"), cmd("forward", 5))
      val scene = buildScene(program, Nil, strict)
      // The scene is in SVG coordinates (y down); goto, setx and sety take turtle coordinates (y up).
      val targets = List(Point(10.0, 0.0), Point(20.0, -30.0), Point(40.0, -30.0), Point(40.0, -50.0), Point(0.0, 0.0), Point(5.0, 0.0))
      assertEquals(scene.lines.size, targets.size)
      scene.lines.zip(targets).foreach { (line, target) =>
        point(line.end, target.x, target.y)
        assertEquals(line.jump, penUp)
      }
      assertEquals(scene.angles, Nil)
  }

  test("setheading cancels a pending turn; clear and reset discard angle references") {
    val scene = buildScene(List(cmd("forward", 10), cmd("right", 30), cmd("setheading", 90), cmd("forward", 20)), Nil, strict)
    assertEquals(scene.angles, Nil)
    point(scene.lines.last.end, 10, -20)
    for command <- List("clear", "reset") do
      val cleared = buildScene(List(cmd("forward", 10), cmd("right", 90), cmd(command), cmd("forward", 20), cmd("left", 90), cmd("forward", 10)), Nil, strict)
      assertEquals(cleared.lines.size, 2)
      assertEquals((cleared.angles.head.lineBefore, cleared.angles.head.lineAfter), (0, 1))
      if command == "reset" then point(cleared.lines.head.end, 20, 0)
      else point(cleared.lines.head.end, 10, 20)
  }

  test("expected segments match once in either direction, repeats are duplicates and missing segments have correct coordinates") {
    val expected = List(LineToRender(Point(10.0, 0.0), Point(0.0, 0.0)), LineToRender(Point(10.0, 0.0), Point(10.0, 10.0)), LineToRender(Point(2.0, 3.0), Point(4.0, 5.0)))
    val scene = buildScene(List(cmd("forward", 10), cmd("backward", 10), cmd("forward", 10), cmd("right", 90), cmd("forward", 10)), expected, strict)
    assertEquals(scene.lines.map(_.result), List(LineResult.Correct, LineResult.Duplicate, LineResult.Duplicate, LineResult.Correct, LineResult.Missing))
    point(scene.lines.last.start, 2, 3)
    point(scene.lines.last.end, 4, 5)
    val graph = new Graph
    graph.render(Nil, expected)
    graph.lines.zip(expected).foreach { (segment, line) =>
      point(graph.coords(graph.parent(segment, 0)), line.start.x, -line.start.y)
      point(graph.coords(graph.parent(segment, 1)), line.end.x, -line.end.y)
    }
  }

  // Each angle once per direction; whether the expected segment is missing alternates.
  for
    turn <- List("left", "right")
    (degrees, index) <- List(30.0, 90.0, 120.0, 270.0).zipWithIndex
    missing = (index + (if turn == "left" then 0 else 1)) % 2 == 1
  do
    test(s"expected graphic overlays: $turn($degrees), missing=$missing, with hover") {
      val expectedProgram = List(cmd("penup"), cmd("forward", 50), cmd("pendown"), cmd(turn, degrees), cmd("forward", 40))
      val expected = TurtleGraphic.TurtleGraphicProgram(expectedProgram)
      val actual = if missing then Nil else expectedProgram
      val scene = buildScene(actual, expected, ShapeComparison(strict))
      assertEquals(scene.lines.map(_.result), List.fill(2)(if missing then LineResult.Missing else LineResult.Correct))
      assertEquals(scene.lines.map(_.jump), List(true, false))
      val signed = if turn == "left" then degrees else -degrees
      val angle = scene.angles.head
      point(angle.vertex, 50, 0)
      assertEquals(angle.degrees, signed)
      assertEquals((angle.lineBefore, angle.lineAfter), (0, 1))
      val graph = new Graph
      graph.render(actual, graphic = Some(expected))
      val arc = graph.ofKind("curve").head
      val radius = graph.radius(arc)
      val radians = math.toRadians(signed)
      val start = Point(50 - radius, 0.0)
      val end = Point(50 + radius * math.cos(radians), radius * math.sin(radians))

      def verifyCoordinates(): Unit =
        val effectiveTurn = ((signed + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        val (first, last) = if effectiveTurn > 0 then (end, start) else (start, end)
        val (center, firstPoint, lastPoint) = graph.sector(arc)
        point(firstPoint, first.x, first.y)
        point(center, 50, 0)
        point(lastPoint, last.x, last.y)
        graph.lines.zip(scene.lines).foreach { (segment, line) =>
          point(graph.coords(graph.parent(segment, 0)), line.start.x, -line.start.y)
          point(graph.coords(graph.parent(segment, 1)), line.end.x, -line.end.y)
          assertEquals(segment.attrs.cssClass.asInstanceOf[String].split(" ").contains("turtle-line--jump"), line.jump)
        }

      verifyCoordinates()
      (graph.lines :+ arc).foreach { obj =>
        obj.fire("over")
        assertEquals(graph.angleLabel, Some((s"${math.abs(180.0 - degrees % 360.0).toInt}°", true)))
        verifyCoordinates()
        obj.fire("out")
        assertEquals(graph.angleLabel.map(_._2), Some(false))
        verifyCoordinates()
      }
    }

  test("dense scenes batch object creation into one final JSXGraph update") {
    val graph = new Graph(batchUpdates = true)
    graph.render(List(cmd("forward", 10), cmd("right", 90), cmd("forward", 10)))
    assertEquals(graph.updateCalls.toList, List(("suspend", 0), ("resume", graph.objects.size)))
    val fallback = new Graph
    fallback.render(List(cmd("forward", 10)))
    assertEquals(fallback.updateCalls.toList, List(("update", fallback.objects.size)))
  }

  test("dense repeating patterns retain all lines with representative angle overlays") {
    val graph = new Graph(batchUpdates = true)
    val polygon = List.fill(180)(List(cmd("forward", 3), cmd("right", 2))).flatten
    graph.render(polygon)
    assertEquals(graph.lines.size, 180)
    assertEquals(graph.ofKind("curve").size, 1)
  }
