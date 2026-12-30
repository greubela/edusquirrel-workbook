package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.vm.execution.turtle.TurtleGraphic

import it.evadid.core.datastructures.geometry.{Line, Point}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.execution.turtle.SegmentArrangement
import it.evadid.vm.execution.turtle.TurtleDrawingComparison
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.execution.turtle.SegmentArrangement.Piece
import it.evadid.vm.execution.turtle.TurtleDrawingComparison.Segment
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.vm.conversion.layer.Messages
import it.evadid.vm.state.snap.SnapBlockCatalog
import it.evadid.vm.execution.turtle.TurtleGraphic.{Angle, Movement}

import scala.util.Try

/** Direction-independent grading of the drawings' canonical pieces; traversal order and how strokes are split at
  * crossings and collinear joins are irrelevant (see `compareLines`).
  */
object TurtleGradingLogic {

  import TurtleLineStatus.*

  /** DUPLICATE: a piece drawn again over a target piece that an earlier stroke already matched; like an unexpected
    * stroke it keeps the drawing from being correct, but it is shown apart from strokes that match no target line.
    * WRONG_COLOR: a piece in the place of a target piece whose color the target prescribes ([[colorMatches]]), drawn in
    * another color.
    */
  enum TurtleLineStatus {
    case CORRECT, EXPECTED_BUT_MISSING, EXISTING_BUT_UNEXPECTED, DUPLICATE, WRONG_COLOR
  }

  /** Whether `drawn` has the color of `target`: a target prescribes the color it was drawn in once its program set one
    * ([[Movement.color]]); before that, any color is right.
    */
  def colorMatches(drawn: Movement, target: Movement): Boolean = target.color.forall(drawn.color.contains)

  /** expectedIndex identifies the matched or missing target movement, including duplicates. */
  case class GradingLine(line: Line[Double], status: TurtleLineStatus, jump: Boolean = false,
      expectedIndex: Option[Int] = None)

  case class TurtleGraphicComparison(actual: TurtleGraphic, expected: TurtleGraphic,
      tolerance: Double = 1e-7, gradeJumps: Boolean = true, coverage: Boolean = false) {
    require(tolerance.isFinite && tolerance >= 0, "Turtle tolerance must be finite and nonnegative")
    lazy val linesOfActual: Seq[Movement] = actual.renderMovements
    lazy val linesOfExpected: Seq[Movement] = expected.renderMovements
    lazy val difference: Seq[GradingLine] = if coverage then {
      def segments(movements: Seq[Movement]): Seq[Segment] = movements.filterNot(_.jump).map(m => Segment(m.start, m.end)).toList

      val expectedSegments = segments(linesOfExpected)
      val actualSegments = segments(linesOfActual)
      val missing = TurtleDrawingComparison.uncoveredSegments(expectedSegments, actualSegments, tolerance).toSet
      val extra = TurtleDrawingComparison.uncoveredSegments(actualSegments, expectedSegments, tolerance)
      // A target line in a prescribed color is covered only by lines of that color.
      val wrongColor = linesOfExpected.filterNot(_.jump).flatMap(_.color).distinct.flatMap { color =>
        TurtleDrawingComparison.uncoveredSegments(segments(linesOfExpected.filter(_.color.contains(color))),
          segments(linesOfActual.filter(_.color.contains(color))), tolerance)
      }.toSet
      linesOfExpected.zipWithIndex.filterNot(_._1.jump).map { (movement, index) =>
        val segment = Segment(movement.start, movement.end)
        GradingLine(movement.line, if missing.contains(segment) then TurtleLineStatus.EXPECTED_BUT_MISSING
          else if wrongColor.contains(segment) then TurtleLineStatus.WRONG_COLOR else TurtleLineStatus.CORRECT,
          expectedIndex = Some(index))
      }.toList ++ extra.map(segment => GradingLine(Line(segment.from, segment.to), TurtleLineStatus.EXISTING_BUT_UNEXPECTED))
    } else compareLines(linesOfActual, linesOfExpected, tolerance, gradeJumps)
    lazy val verdict: Verdict = {
      val graded = difference.filter(line => gradeJumps || !line.jump)
      if graded.forall(_.status == TurtleLineStatus.CORRECT) then Verdict.Correct
      else if graded.exists(_.status == TurtleLineStatus.CORRECT) then Verdict.PartiallyCorrect
      else Verdict.Incorrect
    }

    /** Target angles refer to the lines of their target movements at their vertex, also when those lines are
      * missing, duplicated or split into pieces.
      */
    lazy val angles: Seq[Angle] = {
      val lines = difference.zipWithIndex.groupBy(_._1.expectedIndex)

      def at(movement: Int, vertex: Point[Double]): Option[Int] =
        lines.getOrElse(Some(movement), Nil).minByOption { (graded, _) =>
          val line = graded.line
          math.min(math.hypot(line.start.x - vertex.x, line.start.y - vertex.y), math.hypot(line.end.x - vertex.x, line.end.y - vertex.y))
        }.map(_._2)

      expected.renderAngles.filter { angle =>
        gradeJumps || (!linesOfExpected(angle.lineBefore).jump && !linesOfExpected(angle.lineAfter).jump)
      }.flatMap { angle =>
        for {
          before <- at(angle.lineBefore, angle.vertex)
          after <- at(angle.lineAfter, angle.vertex)
        } yield angle.copy(lineBefore = before, lineAfter = after)
      }.toList
    }
  }

  /** Why a drawing cannot be compared or shown, in words for the student. */
  enum TurtleDrawingProblem(val text: MessageText) {
    case TooLarge extends TurtleDrawingProblem(Messages("TurtleDrawingTooLarge"))
    case NotComparable extends TurtleDrawingProblem(Messages("TurtleDrawingNotComparable"))
    case OutsideDisplayRange extends TurtleDrawingProblem(Messages("TurtleDrawingOutsideDisplayRange"))
  }

  /** A drawing within the limits ([[checked]]): its drawn lines without pen-up travel and zero-length moves, and for
    * each kept movement of [[TurtleGraphic.renderMovements]] its index among `lines`.
    */
  final case class CheckedDrawing(graphic: TurtleGraphic, lines: Seq[Segment], lineIndexes: Map[Int, Int])

  /** The absolute distance within which [[TurtleDrawingPolicy.Coverage]] counts a target line as covered. */
  val coverageTolerance = 0.25
  private val maxCommands = 10000
  private val maxSamples = 20000L
  private val maxComparisons = 4000000L

  /** The one comparison of a drawing with its target, shared by every grader, hint and preview: both drawings are
    * [[checked]] and the comparison's work is bounded before it runs.
    */
  def assess(actual: TurtleGraphic, expected: TurtleGraphic, policy: TurtleDrawingPolicy): Either[TurtleDrawingProblem, TurtleGraphicComparison] =
    for {
      drawn <- checked(actual)
      target <- checked(expected)
      _ <- withinComparisonWork(drawn, target, policy)
    } yield compare(actual, expected, policy)

  /** The verdict of [[assess]]: a drawing that cannot be compared is incorrect. With [[TurtleDrawingPolicy.AnyDrawing]]
    * there is no target: a drawing that can be shown and draws at least one line is correct.
    */
  def verdict(actual: TurtleGraphic, expected: TurtleGraphic, policy: TurtleDrawingPolicy): Verdict =
    if policy == TurtleDrawingPolicy.AnyDrawing then
      if checked(actual).exists(_.graphic.renderLines.nonEmpty) then Verdict.Correct else Verdict.Incorrect
    else assess(actual, expected, policy).fold(_ => Verdict.Incorrect, _.verdict)

  private def compare(actual: TurtleGraphic, expected: TurtleGraphic, policy: TurtleDrawingPolicy): TurtleGraphicComparison =
    TurtleGraphicComparison(actual, expected, tolerance = if policy == TurtleDrawingPolicy.Coverage then coverageTolerance else 1e-7,
      gradeJumps = policy == TurtleDrawingPolicy.Segments, coverage = policy == TurtleDrawingPolicy.Coverage)

  private def withinComparisonWork(actual: CheckedDrawing, expected: CheckedDrawing, policy: TurtleDrawingPolicy)
  : Either[TurtleDrawingProblem, Unit] = {
    def samples(lines: Seq[Segment]): Long = lines.foldLeft(0L) { (total, line) =>
      val count = math.ceil(line.length / (coverageTolerance / 2.0)) + 1.0
      if !count.isFinite || count > maxSamples then maxSamples + 1
      else (total + count.toLong).min(maxSamples + 1)
    }

    lazy val actualSamples = samples(actual.lines)
    lazy val expectedSamples = samples(expected.lines)
    val coverageTooLarge = policy == TurtleDrawingPolicy.Coverage && (actualSamples > maxSamples ||
      expectedSamples > maxSamples || actualSamples * expected.lines.size + expectedSamples * actual.lines.size > maxComparisons)
    val movementsTooMany = actual.graphic.renderMovements.size.toLong * expected.graphic.renderMovements.size > maxComparisons
    Either.cond(!coverageTooLarge && !movementsTooMany, (), TurtleDrawingProblem.TooLarge)
  }

  /** `graphic` if it can be compared and shown: only comparable commands with finite arguments, bounded tracing work
    * and a padded bounding box that can be displayed. Reuses the graphic's cached trace.
    */
  def checked(graphic: TurtleGraphic): Either[TurtleDrawingProblem, CheckedDrawing] = {
    val commands = graphic.toTurtleProgram
    val traceWork = if commands.size > maxCommands then Left(TurtleDrawingProblem.TooLarge)
    else commands.foldLeft[Either[TurtleDrawingProblem, Long]](Right(0L)) { (total, command) =>
      for {
        sum <- total
        work <- checkedTraceWork(command)
        next = sum + work
        _ <- Either.cond(next <= maxSamples, (), TurtleDrawingProblem.TooLarge)
      } yield next
    }
    // Tracing rejects positions that leave the finite numbers.
    traceWork.flatMap(_ => Try(graphic.renderMovements.toList).toOption.toRight(TurtleDrawingProblem.OutsideDisplayRange)).flatMap { movements =>
      if movements.size > maxSamples then Left(TurtleDrawingProblem.TooLarge)
      else {
        val selected = movements.zipWithIndex.filter { (movement, _) =>
          !movement.jump && math.hypot(movement.end.x - movement.start.x, movement.end.y - movement.start.y) > 1e-9
        }
        val lines = selected.map((movement, _) => Segment(movement.start, movement.end))
        val lineIndexes = selected.zipWithIndex.map { case ((_, original), rendered) => original -> rendered }.toMap
        Either.cond(displayable(movements.flatMap(movement => List(movement.start, movement.end)) :+ Point(0.0, 0.0)),
          CheckedDrawing(graphic, lines, lineIndexes), TurtleDrawingProblem.OutsideDisplayRange)
      }
    }
  }

  /** The tracing work of one comparable command: the drawing commands as [[TurtleGraphic]] traces them, decoration at
    * no cost. Commands that cannot be compared (unsupported or malformed calls, whose arguments no operation takes,
    * `towards`, circles with steps, which the trace draws round, stitches) or are too large are problems.
    */
  private def checkedTraceWork(command: TurtleCommand[Double]): Either[TurtleDrawingProblem, Long] = {
    import TurtleCommand.{Left as TurnLeft, Right as TurnRight, *}
    def arc(extent: Double): Either[TurtleDrawingProblem, Long] = {
      val steps = math.max(8L, math.round(math.abs(extent) / 10.0))
      Either.cond(steps <= 10000, steps, TurtleDrawingProblem.TooLarge)
    }

    if command.args.exists(!_.isFinite) then Left(TurtleDrawingProblem.NotComparable)
    else command match {
      case Circle(_, extent, None) => arc(extent.getOrElse(360.0))
      case ArcLeft(_, extent) => arc(extent)
      case ArcRight(_, extent) => arc(extent)
      case Dot(_) => Right(256L)
      case Forward(_) | Backward(_) | TurnLeft(_) | TurnRight(_) | SetHeading(_) | SetX(_) | SetY(_) | Goto(_, _) | PenUp | PenDown |
           Home | Clear | Reset => Right(1L)
      case PenSize(_) | Speed(_) | ShowTurtle | HideTurtle | Color(_) | Write(_) => Right(0L)
      case Unsupported(name, numeric, text) if snapDecoration(name.universalInterpretation(), numeric.size + text.size) => Right(0L)
      case _ => Left(TurtleDrawingProblem.NotComparable)
    }
  }

  /** Snap's pen and control blocks that no turtle command describes (`wait`), called by their selector (`doWait`),
    * do not change the compared geometry.
    */
  private def snapDecoration(name: String, arity: Int): Boolean =
    SnapBlockCatalog.Primitives.exists { primitive =>
      Set(SnapBlockCatalog.PaletteTab.Pen, SnapBlockCatalog.PaletteTab.Control).contains(primitive.tab) && arity == primitive.arity &&
        primitive.snapSelector.toLowerCase == name.replace("_", "").toLowerCase
    }

  /** Whether the points' bounding box, padded as the board pads it, can be displayed. */
  private def displayable(points: List[Point[Double]]): Boolean = {
    val xs = points.map(_.x)
    val ys = points.map(_.y)
    val span = math.max(math.max(xs.max - xs.min, ys.max - ys.min), 1.0)
    val padding = span * 0.12
    points.forall(point => point.x.isFinite && point.y.isFinite) &&
      List(xs.min - padding, xs.max + padding, ys.min - padding, ys.max + padding).forall(_.isFinite)
  }

  /** Compares the drawings' canonical pieces ([[SegmentArrangement]]), so lines may be split differently at crossings,
    * shared endpoints and collinear joins. Each target piece is drawn once: a further copy is a duplicate. A piece in
    * the place of a target piece is in the wrong color unless [[colorMatches]]. Drawn lines
    * are listed in drawing order, then the missing parts of target lines; consecutive pieces of one movement with the
    * same result form one line.
    */
  def compareLines(actual: Seq[Movement], expected: Seq[Movement], tolerance: Double = 0.1,
      gradeJumps: Boolean = true): Seq[GradingLine] = {
    require(tolerance.isFinite && tolerance >= 0, "Turtle tolerance must be finite and nonnegative")
    require((actual.iterator ++ expected.iterator).forall { movement =>
      List(movement.start.x, movement.start.y, movement.end.x, movement.end.y).forall(_.isFinite)
    }, "Turtle comparison coordinates must be finite")

    def graded(movement: Movement): Boolean = gradeJumps || !movement.jump

    val targets = expected.zipWithIndex.filter((movement, _) => graded(movement)).toVector
    val drawn = actual.zipWithIndex.filter((movement, _) => graded(movement)).toVector
    val arrangement = SegmentArrangement((targets ++ drawn).map((movement, _) => Segment(movement.start, movement.end)), tolerance)

    def key(piece: Piece, movement: Movement) = (piece.key, movement.jump)

    val targetPieces = targets.zip(arrangement.pieces)
    val occurrences = targetPieces.flatMap { case ((movement, index), pieces) =>
      pieces.map(piece => key(piece, movement) -> index)
    }.groupMap(_._1)(_._2).view.mapValues(_.toList).toMap
    // Each drawn piece takes the first target occurrence still open; once all are taken, it is a duplicate.
    val (open, drawnLines) = drawn.zip(arrangement.pieces.drop(targets.size)).foldLeft(
      (occurrences, Map.empty[Int, Seq[GradingLine]])) { case ((open, lines), ((movement, actualIndex), pieces)) =>
      val (left, results) = pieces.foldLeft((open, Vector.empty[PieceResult])) { case ((open, results), piece) =>
        open.get(key(piece, movement)) match {
          case Some(index :: rest) =>
            val status = if colorMatches(movement, expected(index)) then CORRECT else WRONG_COLOR
            (open.updated(key(piece, movement), rest), results :+ PieceResult(piece, status, Some(index)))
          case Some(Nil) => (open, results :+ PieceResult(piece, DUPLICATE, None))
          case None => (open, results :+ PieceResult(piece, EXISTING_BUT_UNEXPECTED, None))
        }
      }
      (left, lines.updated(actualIndex, joined(results, arrangement, movement.jump)))
    }
    val existing = actual.zipWithIndex.flatMap { (movement, index) =>
      drawnLines.getOrElse(index, List(GradingLine(movement.line, TurtleLineStatus.CORRECT, jump = true)))
    }
    val missing = targetPieces.flatMap { case ((movement, index), pieces) =>
      val results = pieces.map { piece =>
        val status = if open.get(key(piece, movement)).exists(_.contains(index)) then EXPECTED_BUT_MISSING else CORRECT
        PieceResult(piece, status, Some(index))
      }
      joined(results, arrangement, movement.jump).filter(_.status == EXPECTED_BUT_MISSING)
    }
    (existing ++ missing).toList
  }

  private final case class PieceResult(piece: Piece, status: TurtleLineStatus, expectedIndex: Option[Int])

  /** Joins consecutive pieces of one movement that have the same result. */
  private def joined(results: Seq[PieceResult], arrangement: SegmentArrangement.Arrangement, jump: Boolean): List[GradingLine] =
    results.foldRight(List.empty[List[PieceResult]]) { (result, runs) =>
      runs match {
        case (run@next :: _) :: rest if next.status == result.status && next.expectedIndex == result.expectedIndex =>
          (result :: run) :: rest
        case _ => List(result) :: runs
      }
    }.map { run =>
      GradingLine(Line(arrangement.points(run.head.piece.from), arrangement.points(run.last.piece.to)), run.head.status,
        jump, run.head.expectedIndex)
    }
}
