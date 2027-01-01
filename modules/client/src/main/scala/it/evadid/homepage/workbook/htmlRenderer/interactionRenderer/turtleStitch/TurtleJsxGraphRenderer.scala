package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import com.raquo.airstream.web.DomEventStream
import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.color.RGBColor
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.{Loadable, LoadableSignals}
import it.evadid.homepage.webElements.basic.{PreviewTurns, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.ContentFrame
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{TurtleScene, TurtleSceneSvg}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene.*
import it.evadid.facades
import it.evadid.facades.JSXGraph
import org.scalajs.dom

import scala.scalajs.concurrent.JSExecutionContext
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.util.control.NonFatal
import scala.util.Try


/** Shows a [[TurtleScene]]: at once as a static image ([[TurtleSceneSvg]]), and as an interactive JSXGraph board (zoom,
  * pan, angles and coordinates near the pointer) once a learner turns to it, or in idle time while it is in sight. A
  * board costs tens of milliseconds to build, many times the image, and a section shows dozens of drawings of which a
  * learner explores few. A drawing inside an `inert` element, which nobody can turn to (the preview on a card that opens
  * an editor), stays an image.
  *
  * JSXGraph is loaded on demand when the first board is built.
  */
object TurtleJsxGraphRenderer:

  /** The label of a board's button that returns it to its initial view; each caller puts it into words. */
  val ResetViewLabel: LanguageMapContentId = InteractionEditorLabel.Editor("ResetView")

  /** Inserts one panel per scene. Each new scene replaces the whole panel, shown as an image again until it is turned
    * to: a reused JSXGraph board does not return to its default view (zoom, bounds). An unchanged scene keeps its panel.
    */
  def render(scenes: Signal[TurtleScene], title: String, resetText: Signal[String]): Modifier[HtmlElement] =
    child <-- scenes.distinct.map(scene => render(scene, title, resetText))

  /** A panel showing `scene`, released on unmount. Once its board is built, its button named `resetText` (in the
    * content frame's corner row, left of its enlarge button) returns the board from zooming and panning to its initial
    * view, as a double click does.
    */
  def render(scene: TurtleScene, title: String, resetText: Signal[String]): Element = render(scene, Val(title), resetText)

  /** As above, with a title that may change (e.g. with the user's language): a new title only relabels the panel,
    * which keeps its drawing, zoom and bounds.
    */
  def render(scene: TurtleScene, title: Signal[String], resetText: Signal[String]): Element = {
    val board = Var(Option.empty[Shown])
    // Whether a learner turned to the drawing: pointed at it, focused, scrolled or touched it, or enlarged its frame.
    val turnedTo = Var(false)
    // Whether the panel shows why it cannot draw the scene, in place of image and board.
    val unavailable = Var(false)
    val turnTo = (_: dom.Event) => if !turnedTo.now() then turnedTo.set(true)
    val titles = title.map(boardTitle).distinct
    val reset = button(typ := "button", cls := "turtle-board__reset", aria.label <-- resetText, L.title <-- resetText,
      UiIcon.ResetView.element,
      // The image has no view to reset: the button shows with the board.
      display <-- board.signal.map(_.fold("none")(_ => "")),
      // A press on the button must not start panning the board under it.
      onMouseDown.stopPropagation --> (_ => ()), new EventProp[dom.PointerEvent]("pointerdown").stopPropagation --> (_ => ()),
      onDblClick.stopPropagation --> (_ => ()),
      onClick --> (_ => board.now().foreach(_.resetView())))

    def fail(container: dom.html.Div, message: String): Unit = {
      unavailable.set(true)
      showError(container, message)
    }

    def drawImage(container: dom.html.Div, size: PreviewTurns.Size): Unit =
      if board.now().isEmpty && !unavailable.now() then TurtleSceneSvg.svg(scene, size.width, size.height) match {
        case Right(image) =>
          container.insertAdjacentHTML("beforeend", image)
          container.setAttribute("aria-busy", "false")
        case Left(_) => fail(container, OutsideRange)
      }

    def show(container: dom.html.Div, title: String): Unit =
      Try(this.board(container, scene, title)).toEither.left.map(_ => Unavailable).flatMap(_.left.map(_ => OutsideRange)) match {
        case Right(created) =>
          board.set(Some(created))
          // JSXGraph empties its container when it creates the board. The button then joins the corner row of the
          // content frame around the board, left of its enlarge button, or else stands in the board's own corner.
          Option(container.closest(".content-frame")).flatMap(frame => Option(frame.querySelector(s":scope > .${ContentFrame.ControlsClass}")))
            .fold(container.appendChild(reset.ref))(controls => controls.insertBefore(reset.ref, controls.firstChild))
          container.setAttribute("aria-busy", "false")
        case Left(message) => fail(container, message)
      }

    div(
      cls := "turtle-gradig-panel",
      aria.busy := true,
      // A drawing is reachable by keyboard: focusing it builds the board, whose gestures the wheel and pointer drive.
      tabIndex := 0,
      aria.label <-- titles,
      reset,
      new EventProp[dom.PointerEvent]("pointerenter") --> turnTo, new EventProp[dom.FocusEvent]("focusin") --> turnTo, onWheel --> turnTo,
      new EventProp[dom.TouchEvent]("touchstart") --> turnTo,
      // An enlarged frame shows the drawing to explore.
      onMountBind(context => Option(context.thisNode.ref.closest(".content-frame")).fold(EventStream.empty)(frame =>
        DomEventStream[dom.Event](frame, "toggle")) --> turnTo),
      // A section's images draw one per browser task, those near the visible area first ([[PreviewTurns]]); an image in
      // sight then becomes its board in idle time.
      onMountBind(context => Signal.fromFuture(PreviewTurns.turnFor(context.thisNode.ref, context.owner))(using JSExecutionContext.queue) -->
        (_.foreach(drawImage(context.thisNode.ref, _)))),
      onMountCallback(context => if context.thisNode.ref.closest("[inert]") == null then
        PreviewTurns.idleTurnFor(context.thisNode.ref, context.owner).foreach(_ =>
          if !turnedTo.now() then turnedTo.set(true))(using JSExecutionContext.queue)),
      onMountBind(context => turnedTo.signal.flatMapSwitch(if _ then libraryLoaded else Val(Loadable.Pending)).combineWith(titles) --> {
        case (Loadable.Ready(_), text) => if board.now().isEmpty && !unavailable.now() then show(context.thisNode.ref, text)
        // Without the library the drawing stays an image, which shows it whole, only without exploring it.
        case (Loadable.Failed(_), _) => ()
        case (Loadable.Pending, _) => ()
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

  private val OutsideRange = "This drawing is outside the supported display range."
  private val Unavailable = "The drawing preview is unavailable. Try reloading the page."

  private def showError(container: dom.html.Div, message: String): Unit = {
    container.setAttribute("aria-busy", "false")
    container.classList.add("turtle-gradig-panel--unavailable")
    container.textContent = message
  }

  /** A board drawn on the page and how to return it to the view it was created with. */
  final case class Shown(board: JSXGraph.Board, resetView: () => Unit)

  /** Builds the board of `scene` in `container`, fitted to the container's measured size; or why no board can display
    * the scene ([[TurtleScene.displayBounds]]). A library failure while building throws, after releasing the board.
    */
  private[turtleStitch] def board(container: dom.html.Div, scene: TurtleScene, title: String): Either[String, Shown] =
    TurtleScene.displayBounds(scene).map { found =>
      // With `keepaspectratio`, JSXGraph fits only one axis of the bounding box to the board, so the box takes the
      // board's shape ([[TurtleScene.fitToRatio]]).
      val bounds = fitToRatio(found, containerRatio(container))
      container.classList.add("turtle-gradig-panel")

      // SVG tick labels avoid a forced HTML layout for each label on every board update. Their class lets the page show
      // them only while the board is hovered or focused; the axes' names stay visible. The static image places its
      // names to match (`TurtleSceneSvg`), with offsets of its own since JSXGraph anchors these labels its own way.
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

  /** The aspect ratio of `container`, measured (which lays out the page if it changed since). */
  private def containerRatio(container: dom.html.Div): Double = {
    def dimension(name: String): Double = container.asInstanceOf[js.Dynamic].selectDynamic(name).asInstanceOf[Any] match
      case value: Double => value
      case _ => 0.0

    ratio(dimension("clientWidth"), dimension("clientHeight"))
  }

  private val hoverLabel = js.Dynamic.literal(display = "internal", layer = Layer.Points, cssClass = "turtle-hover-label",
    highlightCssClass = "turtle-hover-label")

  /** Whether the board can batch object creation; dense embroidery targets otherwise redraw the board after each object. */
  private def canSuspendUpdates(board: JSXGraph.Board): Boolean =
    val dynamic = board.asInstanceOf[js.Dynamic]
    js.typeOf(dynamic.selectDynamic("suspendUpdate")) == "function" && js.typeOf(dynamic.selectDynamic("unsuspendUpdate")) == "function"

  /** Creates the scene's objects in one suspended update. Angles are filled curves: JSXGraph angle objects
    * end the suspended update and redraw the whole board for every angle.
    */
  private def draw(board: JSXGraph.Board, scene: TurtleScene, bounds: Array[Double]): Unit =
    val canBatch = canSuspendUpdates(board)
    if canBatch then board.suspendUpdate()

    val pointObjects: Map[Point[Double], js.Dynamic] =
      scene.lines.flatMap(line => List(line.start, line.end)).distinct.map { point =>
        point -> board.create("point", js.Array(point.x, -point.y), js.Dynamic.literal(
          name = "", fixed = true, showInfobox = false, label = hoverLabel, layer = Layer.Points,
          cssClass = "turtle-point", highlightCssClass = "turtle-point is-emphasized"))
      }.toMap

    def showColor(drawn: js.Dynamic, color: Option[RGBColor]): Unit =
      penColor(color).foreach(css => drawn.rendNode.style.setProperty(PenColorVariable, css))

    // The template lies beneath everything and takes no part in hovering.
    scene.template.foreach { line =>
      board.create("segment", js.Array(js.Array(line.start.x, -line.start.y), js.Array(line.end.x, -line.end.y)), js.Dynamic.literal(
        cssClass = "turtle-line turtle-line--template", highlightCssClass = "turtle-line turtle-line--template", fixed = true,
        layer = Layer.Template, withLabel = false, point1 = js.Dynamic.literal(visible = false), point2 = js.Dynamic.literal(visible = false)))
    }

    val segments: Map[Int, js.Dynamic] = scene.lines.zipWithIndex.map { (line, index) =>
      val classes = lineClasses(line)
      val segment = board.create("segment", js.Array(pointObjects(line.start), pointObjects(line.end)), js.Dynamic.literal(
        cssClass = classes, highlightCssClass = classes, fixed = true, layer = layer(line)))
      showColor(segment, line.color)
      index -> segment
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
      val arrow = headingArrow(toBoard(position), heading, bounds)
      board.create("segment", js.Array(js.Array(arrow.shaft._1.x, arrow.shaft._1.y), js.Array(arrow.shaft._2.x, arrow.shaft._2.y)),
        js.Dynamic.literal(fixed = true, withLabel = false, cssClass = "turtle-heading", highlightCssClass = "turtle-heading",
          layer = Layer.Heading, point1 = js.Dynamic.literal(visible = false), point2 = js.Dynamic.literal(visible = false)))
      board.create("curve", js.Array(arrow.head.map(_.x).toJSArray, arrow.head.map(_.y).toJSArray), js.Dynamic.literal(
        fixed = true, withLabel = false, cssClass = "turtle-heading-head", highlightCssClass = "turtle-heading-head",
        layer = Layer.Heading))
    }

    scene.marker.foreach { position =>
      board.create("point", js.Array(position.x, -position.y), js.Dynamic.literal(
        name = "", fixed = true, showInfobox = false, withLabel = false, size = MarkerRadius, layer = Layer.Marker,
        cssClass = "turtle-marker", highlightCssClass = "turtle-marker"))
    }

    // SVG text standing on its position, like the static image's: JSXGraph writes its own colour into the style of HTML text.
    scene.texts.foreach { text =>
      showColor(board.create("text", js.Array(text.position.x, -text.position.y, text.text), js.Dynamic.literal(
        fixed = true, display = "internal", anchorY = "bottom", layer = Layer.Texts, cssClass = "turtle-text", highlightCssClass = "turtle-text")), text.color)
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

  /** How close to the pointer, in pixels, an angle's degrees or a point are labelled. */
  private val NearPointerPixels = 30.0
