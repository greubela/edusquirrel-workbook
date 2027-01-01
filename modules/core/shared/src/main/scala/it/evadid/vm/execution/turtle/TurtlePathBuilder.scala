package it.evadid.vm.execution.turtle

import it.evadid.core.datastructures.vectorShapes.svg.*

import it.evadid.vm.execution.turtle.TurtleCommand

import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.vectorShapes.svg.SvgPathBuilderCommand.*
import it.evadid.vm.execution.turtle.TurtlePathBuilder.{TurtlePenStyle, TurtleState, TurtleStyledSegment}

/** The turtle's rules: where each command leaves it and what it draws. Execution Python states the moves a second time
  * ([[it.evadid.vm.conversion.ExecutionRecording]]), as a Python program asks for its turtle's position in the middle of
  * its run; `TurtleQueriesInPythonSpec` keeps both alike.
  */
case class TurtlePathBuilder[T: Fractional](
    startPoint: Point[T],
    turtleState: TurtleState[T],
    turtleCommands: List[TurtleCommand[T]],
    svgPathBuilder: SvgPathBuilderImmutable[T],
    styledSegments: List[TurtleStyledSegment[T]] = Nil,
    currentSegmentPath: SvgPathBuilderImmutable[T]
) {

  def pathBuilderCommands: List[SvgPathBuilderCommand[T]] = svgPathBuilder.furtherCommands

  val N = summon[Fractional[T]];

  import N.*

  lazy val zero = fromInt(0)

  def currentPenStyle: TurtlePenStyle[T] =
    TurtlePenStyle(turtleState.penColor, turtleState.penSize)

  def completedStyledSegments: List[TurtleStyledSegment[T]] =
    flushCurrentSegment.styledSegments

  private def appendGeometry(x: Double, y: Double, draw: Boolean): TurtlePathBuilder[T] = {
    val endPoint = Point[T](Point.doubleToT[T](snapNearZero(x)), Point.doubleToT[T](snapNearZero(y)))
    val applyOp = (path: SvgPathBuilderImmutable[T]) =>
      if draw then path.lineToAbs(endPoint) else path.moveToAbs(endPoint)
    copy(
      turtleState = turtleState.copy(x = endPoint.x, y = endPoint.y),
      svgPathBuilder = applyOp(svgPathBuilder),
      currentSegmentPath = applyOp(currentSegmentPath)
    )
  }

  private def currentSegmentHasStroke: Boolean =
    currentSegmentPath.furtherCommands.exists {
      case _: MoveAbs[?] | _: MoveRel[?] => false
      case _ => true
    }

  def flushCurrentSegment: TurtlePathBuilder[T] = {
    if !currentSegmentHasStroke then this
    else
      val atCurrent = Point[T](turtleState.x, turtleState.y)
      copy(
        styledSegments = styledSegments :+ TurtleStyledSegment(currentSegmentPath, currentPenStyle),
        currentSegmentPath = SvgPathBuilderImmutable[T](atCurrent)
      )
  }

  private def updatePenStyle(color: String, size: T): TurtlePathBuilder[T] =
    if turtleState.penColor == color && turtleState.penSize == size then this
    else
      val flushed = flushCurrentSegment
      flushed.copy(turtleState = flushed.turtleState.copy(penColor = color, penSize = size))

  private def snapNearZero(value: Double): Double =
    if math.abs(value) < 1e-10 then 0.0 else value

  private def wrapHeading(degrees: T): T = {
    val wrapped = ((degrees.toDouble % 360) + 360) % 360
    Point.doubleToT[T](wrapped)
  }

  def forward(distance: T): TurtlePathBuilder[T] = {
    val headingRad = Math.toRadians(turtleState.headingDeg.toDouble)
    val nextX = turtleState.x.toDouble + (Math.cos(headingRad) * distance.toDouble)
    // SVG y-axis grows downward, while turtle math usually grows upward.
    val nextY = turtleState.y.toDouble - (Math.sin(headingRad) * distance.toDouble)
    appendGeometry(nextX, nextY, turtleState.penDown)
  }

  def left(rotationDeg: T): TurtlePathBuilder[T] =
    this.copy(turtleState = turtleState.copy(headingDeg = wrapHeading(turtleState.headingDeg + rotationDeg)))

  def right(rotationDeg: T): TurtlePathBuilder[T] = left(-rotationDeg)

  def backward(distance: T): TurtlePathBuilder[T] = forward(-distance)

  /** The turtle's y coordinate, pointing up as in Python and Snap; the SVG geometry stores it negated. */
  def getY(): T = Point.doubleToT[T](snapNearZero(-turtleState.y.toDouble))

  def heading(): T = turtleState.headingDeg

  def towards(x: T, y: T): T = {
    val dx = x.toDouble - turtleState.x.toDouble
    val dy = y.toDouble - getY().toDouble
    val angleDeg = Math.toDegrees(Math.atan2(dy, dx))
    Point.doubleToT[T](angleDeg)
  }

  def setHeading(degrees: T): TurtlePathBuilder[T] =
    this.copy(turtleState = turtleState.copy(headingDeg = wrapHeading(degrees)))

  /** Moves to turtle coordinates (y up), like `forward`, which draws in the SVG geometry with y down. */
  def goto(x: T, y: T): TurtlePathBuilder[T] = appendGeometry(x.toDouble, -y.toDouble, turtleState.penDown)

  def setX(x: T): TurtlePathBuilder[T] = goto(x, getY())

  def setY(y: T): TurtlePathBuilder[T] = goto(turtleState.x, y)

  def penUp(): TurtlePathBuilder[T] = this.copy(turtleState = turtleState.copy(penDown = false))

  def penDown(): TurtlePathBuilder[T] = this.copy(turtleState = turtleState.copy(penDown = true))

  def showTurtle(): TurtlePathBuilder[T] = this.copy(turtleState = turtleState.copy(visible = true))

  def hideTurtle(): TurtlePathBuilder[T] = this.copy(turtleState = turtleState.copy(visible = false))

  def setPenColor(color: String): TurtlePathBuilder[T] =
    updatePenStyle(color, turtleState.penSize)

  def setPenSize(size: T): TurtlePathBuilder[T] =
    updatePenStyle(turtleState.penColor, size)

  def setStitchMode(mode: String): TurtlePathBuilder[T] =
    this.copy(turtleState = turtleState.copy(stitchMode = mode))

  def clear(): TurtlePathBuilder[T] = {
    val atCurrent = Point[T](turtleState.x, turtleState.y)
    this.copy(
      svgPathBuilder = SvgPathBuilderImmutable[T](atCurrent),
      styledSegments = Nil,
      currentSegmentPath = SvgPathBuilderImmutable[T](atCurrent)
    )
  }

  def home(): TurtlePathBuilder[T] = {
    val moved = goto(zero, zero)
    moved.copy(turtleState = moved.turtleState.copy(headingDeg = turtleState.homeHeadingDeg))
  }

  def reset(): TurtlePathBuilder[T] = TurtlePathBuilder[T]()

  def dot(size: T): TurtlePathBuilder[T] = {
    this.copy(svgPathBuilder = svgPathBuilder.addCenteredCircle(size / fromInt(2)))
  }

  /** Walk a circle like Python turtle (center to the left of the current heading). */
  def circle(radius: T): TurtlePathBuilder[T] = circle(radius, fromInt(360))

  def circle(radius: T, extentDeg: T): TurtlePathBuilder[T] = drawArc(radius, extentDeg, turnLeft = true)

  def arcLeft(radius: T, extentDeg: T): TurtlePathBuilder[T] = drawArc(radius, extentDeg, turnLeft = true)

  def arcRight(radius: T, extentDeg: T): TurtlePathBuilder[T] = drawArc(radius, extentDeg, turnLeft = false)

  /** CPython's `turtle.circle`: chords between points on the circle, with a half turn before and after,
    * so the turtle ends exactly on the circle. `turnLeft = false` mirrors it for `arc_right`.
    */
  private def drawArc(radius: T, extentDeg: T, turnLeft: Boolean, explicitSteps: Option[Int] = None): TurtlePathBuilder[T] = {
    val (steps, length, turn) = TurtlePathBuilder.arcSteps(radius.toDouble, extentDeg.toDouble, turnLeft, explicitSteps)
    val halfTurn = Point.doubleToT[T](turn / 2)
    val stepTurn = Point.doubleToT[T](turn)
    val stepLength = Point.doubleToT[T](length)
    (0 until steps).foldLeft(left(halfTurn))((builder, _) => builder.forward(stepLength).left(stepTurn)).left(-halfTurn)
  }

  def getX(): T = turtleState.x

  /** What `query` reports of this turtle. */
  def answer(query: TurtleQuery): T = query match {
    case TurtleQuery.X => getX()
    case TurtleQuery.Y => getY()
  }

  /** This turtle where `commands` leave it, with an empty drawing: for queries. Keeping the drawing would make a program
    * that asks for its position in a loop slower with the square of its commands for every query.
    */
  def movedBy(commands: Seq[TurtleCommand[T]]): TurtlePathBuilder[T] =
    commands.foldLeft(this)((turtle, command) => turtle.handleCommand(command).clear().copy(turtleCommands = Nil))

  def handleCommand(command: TurtleCommand[T]): TurtlePathBuilder[T] = {
    import TurtleCommand.*
    val updated = command match {
      case Forward(distance) => forward(distance)
      case Backward(distance) => backward(distance)
      case Left(degrees) => left(degrees)
      case Right(degrees) => right(degrees)
      case SetHeading(degrees) => setHeading(degrees)
      case SetX(x) => setX(x)
      case SetY(y) => setY(y)
      case Dot(size) => dot(size)
      case PenSize(size) => setPenSize(size)
      case Goto(x, y) => goto(x, y)
      case ArcLeft(radius, extent) => arcLeft(radius, extent)
      case ArcRight(radius, extent) => arcRight(radius, extent)
      case Circle(radius, extent, steps) =>
        val count = steps.flatMap(value => TurtlePathBuilder.stepCount(value.toDouble))
        require(count.size == steps.size, TurtlePathBuilder.invalidSteps)
        drawArc(radius, extent.getOrElse(fromInt(360)), turnLeft = true, count)
      case Color(color) => setPenColor(color)
      case Stitch(mode, _, _) => setStitchMode(mode.name.universalInterpretation())
      case PenUp => penUp()
      case PenDown => penDown()
      case ShowTurtle => showTurtle()
      case HideTurtle => hideTurtle()
      case Home => home()
      case Reset => reset()
      case Clear => clear()
      case Towards(_, _) | Speed(_) | Write(_) | Unsupported(_, _, _) => this
    }
    updated.copy(turtleCommands = updated.turtleCommands :+ command)
  }

}

object TurtlePathBuilder {
  val SnapHeadingDeg: Double = 90

  /** Why a circle of a number of steps that is none cannot be drawn. */
  val invalidSteps = "Circle steps must be a positive integer"

  /** The steps of a circle a program asks for with the number `steps`; none for a number that is no number of steps
    * ([[invalidSteps]]).
    */
  def stepCount(steps: Double): Option[Int] =
    Option.when(steps >= 1 && steps <= Int.MaxValue && steps == math.rint(steps))(steps.toInt)

  /** Steps, chord length and turn per step of CPython's `turtle.circle(radius, extent)`; shared by the Java `Turtle`. */
  def arcSteps(radius: Double, extent: Double, turnLeft: Boolean, explicitSteps: Option[Int] = None): (Int, Double, Double) = {
    require(explicitSteps.forall(_ > 0), invalidSteps)
    val steps = explicitSteps.getOrElse(1 + (math.min(11 + math.abs(radius) / 6.0, 59.0) * math.abs(extent) / 360.0).toInt)
    val turn = extent / steps
    val length = 2 * radius * math.sin(math.toRadians(turn / 2))
    val (signedLength, signedTurn) = if radius < 0 then (-length, -turn) else (length, turn)
    (steps, signedLength, if turnLeft then signedTurn else -signedTurn)
  }

  case class TurtlePenStyle[T](color: String, size: T)

  case class TurtleStyledSegment[T: Fractional](pathBuilder: SvgPathBuilderImmutable[T], style: TurtlePenStyle[T])

  case class TurtleState[T: Fractional](
      x: T,
      y: T,
      headingDeg: T,
      penDown: Boolean,
      visible: Boolean,
      penColor: String,
      penSize: T,
      stitchMode: String,
      homeHeadingDeg: T
  )

  object TurtleState {

    def initial[T: Fractional](
                                  x: T,
                                  y: T,
                                  headingDeg: T,
                                  penDown: Boolean = true,
                                  visible: Boolean = true
                              ): TurtleState[T] = {
      val N = summon[Fractional[T]]
      TurtleState(
        x,
        y,
        headingDeg,
        penDown,
        visible,
        penColor = "black",
        penSize = N.fromInt(1),
        stitchMode = "running",
        homeHeadingDeg = headingDeg
      )
    }
  }

  def apply[T: Fractional](startPoint: Point[T], turtleCommands: List[TurtleCommand[T]]): TurtlePathBuilder[T] =
    apply(startPoint, turtleCommands, summon[Fractional[T]].fromInt(0))

  def apply[T: Fractional](
                              startPoint: Point[T],
                              turtleCommands: List[TurtleCommand[T]],
                              initialHeadingDeg: T
                          ): TurtlePathBuilder[T] = {
    val initialPath = SvgPathBuilderImmutable[T](startPoint)
    val initial = TurtlePathBuilder[T](
      startPoint,
      TurtleState.initial(startPoint.x, startPoint.y, initialHeadingDeg),
      List(),
      initialPath,
      Nil,
      initialPath
    )
    turtleCommands.foldLeft(initial) { case (builder, cmd) => builder.handleCommand(cmd) }
  }

  def apply[T: Fractional](): TurtlePathBuilder[T] = {
    val zero: T = summon[Fractional[T]].fromInt(0)
    apply(Point[T](zero, zero), Nil)
  }

}
