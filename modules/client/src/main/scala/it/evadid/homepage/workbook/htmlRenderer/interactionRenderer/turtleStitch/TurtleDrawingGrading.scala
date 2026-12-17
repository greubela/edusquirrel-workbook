package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.vectorShapes.svg.TurtleDrawingComparison.Segment
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.TurtleJsxGraphRenderer.{LineResult, RenderedAngle, RenderedLine, Scene}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{TurtleDrawingPolicy, TurtleGraphic, TurtleGradingLogic}
import it.evadid.vm.state.snap.SnapTurtleCatalog

object TurtleDrawingGrading {
  private val tolerance = 0.25
  private val maxCommands = 10000
  private val maxSamples = 20000L
  private val maxComparisons = 4000000L
  private val commandArity = Map(
    "forward" -> 1, "fd" -> 1, "backward" -> 1, "back" -> 1, "bk" -> 1,
    "right" -> 1, "rt" -> 1, "turn" -> 1, "turnright" -> 1, "turn_right" -> 1,
    "left" -> 1, "lt" -> 1, "turnleft" -> 1, "turn_left" -> 1,
    "penup" -> 0, "pen_up" -> 0, "pu" -> 0, "up" -> 0,
    "pendown" -> 0, "pen_down" -> 0, "pd" -> 0, "down" -> 0,
    "goto" -> 2, "gotoxy" -> 2, "goto_x_y" -> 2, "setpos" -> 2, "setposition" -> 2,
    "setx" -> 1, "set_x" -> 1, "setxposition" -> 1,
    "sety" -> 1, "set_y" -> 1, "setyposition" -> 1,
    "change_x" -> 1, "changex" -> 1, "changexposition" -> 1,
    "change_y" -> 1, "changey" -> 1, "changeyposition" -> 1,
    "setheading" -> 1, "set_heading" -> 1, "seth" -> 1,
    "home" -> 0, "clear" -> 0, "clearscreen" -> 0, "reset" -> 0,
    "arc" -> 2, "arcleft" -> 2, "arc_left" -> 2, "arcright" -> 2, "arc_right" -> 2, "dot" -> 1
  ).map((name, arity) => name -> Set(arity)) + ("circle" -> Set(1, 2))

  private final case class Drawing(graphic: TurtleGraphic, lines: Seq[Segment], lineIndexes: Map[Int, Int])

  final case class Assessment(matches: Boolean, scene: Scene)

  def assess(commands: Seq[TurtleCommand[Double]], target: TurtleGraphic, policy: TurtleDrawingPolicy): Assessment = {
    val actual = TurtleGraphic(commands)
    assessment(checkedComparison(actual, target, policy)(TurtleGradingLogic.compare(actual, target, policy)))
  }

  def validateDrawing(commands: Seq[TurtleCommand[Double]]): Unit = {
    checkedDrawing(TurtleGraphic(commands))
    ()
  }

  private def assessment(comparison: TurtleGradingLogic.TurtleGraphicComparison): Assessment =
    Assessment(comparison.gradingStatus.isCorrect, TurtleJsxGraphRenderer.buildScene(comparison))

  /** Rejects drawings too large to compare before `compare` runs. */
  private def checkedComparison(actualGraphic: TurtleGraphic, target: TurtleGraphic, policy: TurtleDrawingPolicy)(
      compare: => TurtleGradingLogic.TurtleGraphicComparison): TurtleGradingLogic.TurtleGraphicComparison = {
    val actual = checkedDrawing(actualGraphic)
    val expected = checkedDrawing(target)

    def samples(lines: Seq[Segment]): Long = lines.foldLeft(0L) { (total, line) =>
      val count = math.ceil(line.length / (tolerance / 2.0)) + 1.0
      if !count.isFinite || count > maxSamples then maxSamples + 1
      else (total + count.toLong).min(maxSamples + 1)
    }

    val actualSamples = samples(actual.lines)
    val expectedSamples = samples(expected.lines)
    if policy == TurtleDrawingPolicy.Coverage && (actualSamples > maxSamples || expectedSamples > maxSamples ||
      actualSamples * expected.lines.size + expectedSamples * actual.lines.size > maxComparisons) then tooLarge()
    if actual.graphic.renderMovements.size.toLong * expected.graphic.renderMovements.size > maxComparisons then tooLarge()
    compare
  }

  def targetScene(target: TurtleGraphic): Scene = drawingScene(checkedDrawing(target))

  def targetScene(target: TurtleGraphic, policy: TurtleDrawingPolicy): Scene = {
    val drawing = checkedDrawing(target)
    if policy == TurtleDrawingPolicy.Coverage then drawingScene(drawing)
    else Scene(drawing.graphic.renderMovements.map(movement =>
      RenderedLine(movement.start, movement.end, LineResult.Neutral, movement.jump)).toList,
      drawing.graphic.renderAngles.map(angle =>
        RenderedAngle(angle.vertex, angle.fromHeading, angle.degrees, angle.lineBefore, angle.lineAfter)).toList,
      texts = drawing.graphic.renderLabels)
  }

  /** `target`'s drawn lines ([[TurtleGraphic.renderLines]], pen-up travel left out) with line `index` standing out, e.g.
    * the line whose statement a reader looks for.
    */
  def highlightedLineScene(target: TurtleGraphic, index: Int): Scene = {
    val drawing = checkedDrawing(target)
    Scene(drawing.graphic.renderLines.zipWithIndex.map((line, lineIndex) =>
      RenderedLine(line.start, line.end, if lineIndex == index then LineResult.Current else LineResult.Neutral, jump = false)).toList,
      Nil, texts = drawing.graphic.renderLabels)
  }

  def drawingScene(commands: Seq[TurtleCommand[Double]]): Scene = drawingScene(checkedDrawing(TurtleGraphic(commands)))

  private def drawingScene(drawing: Drawing): Scene = {
    val angles = drawing.graphic.renderAngles.flatMap { angle =>
      for {
        before <- drawing.lineIndexes.get(angle.lineBefore)
        after <- drawing.lineIndexes.get(angle.lineAfter)
      } yield RenderedAngle(angle.vertex, angle.fromHeading, angle.degrees, before, after)
    }.toList
    Scene(drawing.lines.map(line => RenderedLine(line.from, line.to, LineResult.Neutral, jump = false)), angles,
      texts = drawing.graphic.renderLabels)
  }

  private def tooLarge(): Nothing =
    throw IllegalArgumentException("Your drawing is too large to compare. Check the distances in your program.")

  /** Validates the graphic's commands and display range, reusing its cached trace. */
  private def checkedDrawing(graphic: TurtleGraphic): Drawing = {
    val commands = graphic.toTurtleProgram
    if commands.size > maxCommands then tooLarge()
    commands.foldLeft(0L) { (total, command) =>
      val traceWork = total + checkedTraceWork(command)
      if traceWork > maxSamples then tooLarge()
      traceWork
    }
    val movements = graphic.renderMovements.toList
    if movements.size > maxSamples then tooLarge()
    val selected = movements.zipWithIndex.filter { (movement, _) =>
      !movement.jump && math.hypot(movement.end.x - movement.start.x, movement.end.y - movement.start.y) > 1e-9
    }
    val lines = selected.map((movement, _) => Segment(movement.start, movement.end))
    val lineIndexes = selected.zipWithIndex.map { case ((_, original), rendered) => original -> rendered }.toMap
    checkDisplayRange(movements.flatMap(movement => List(movement.start, movement.end)) :+ Point(0.0, 0.0))
    Drawing(graphic, lines, lineIndexes)
  }

  /** The tracing work of one comparable command; rejects commands that cannot be compared or are too large. */
  private def checkedTraceWork(command: TurtleCommand[Double]): Long = {
    val name = command.name.universalInterpretation()
    val geometry = commandArity.get(name).exists(_.contains(command.args.size)) && command.stringArgs.isEmpty
    if (!geometry && !isDecoration(name, command)) || command.args.exists(!_.isFinite) then
      throw IllegalArgumentException("This drawing uses commands that cannot be compared yet.")
    name match {
      case "circle" | "arc" | "arcleft" | "arc_left" | "arcright" | "arc_right" =>
        val steps = math.max(8L, math.round(math.abs(command.args.lift(1).getOrElse(360.0)) / 10.0))
        if steps > 10000 then tooLarge()
        steps
      case "dot" => 256L
      case _ => if geometry then 1L else 0L
    }
  }

  /** Pen, control, color and visibility commands and written texts do not change the compared geometry. */
  private def isDecoration(name: String, command: TurtleCommand[Double]): Boolean =
    SnapTurtleCatalog.primitiveByPythonName.get(name).exists { primitive =>
      Set(SnapTurtleCatalog.PaletteTab.Pen, SnapTurtleCatalog.PaletteTab.Control).contains(primitive.tab) &&
        command.args.size + command.stringArgs.size == primitive.arity
    } || Set("color", "pencolor", "setcolor").contains(name) && command.args.size == 3 && command.stringArgs.isEmpty ||
      Set("showturtle", "st", "hideturtle", "ht").contains(name) && command.args.isEmpty && command.stringArgs.isEmpty ||
      command.isInstanceOf[TurtleCommand.Write[?]]

  /** Rejects drawings whose padded bounding box cannot be displayed. */
  private def checkDisplayRange(points: List[Point[Double]]): Unit = {
    val xs = points.map(_.x)
    val ys = points.map(_.y)
    val span = math.max(math.max(xs.max - xs.min, ys.max - ys.min), 1.0)
    val padding = span * 0.12
    if points.exists(point => !point.x.isFinite || !point.y.isFinite) ||
      List(xs.min - padding, xs.max + padding, ys.min - padding, ys.max + padding).exists(!_.isFinite) then
      throw IllegalArgumentException("Your drawing exceeds the display range. Check its distances and angles.")
  }
}
