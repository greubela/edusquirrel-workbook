package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.core.datastructures.geometry.{Line, Point}
import it.evadid.core.datastructures.vectorShapes.svg.{SegmentArrangement, TurtleDrawingComparison}
import it.evadid.core.datastructures.vectorShapes.svg.SegmentArrangement.Piece
import it.evadid.core.datastructures.vectorShapes.svg.TurtleDrawingComparison.Segment
import it.evadid.workbook.abstractions.grading.GradingStatus
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGraphic.{Angle, Movement}

/** Direction-independent grading of the drawings' canonical pieces; traversal order and how strokes are split at
 * crossings and collinear joins are irrelevant (see `compareLines`).
 */
object TurtleGradingLogic {
  import TurtleLineStatus.*

  /** DUPLICATE: a piece drawn again over a target piece that an earlier stroke already matched; like an unexpected
    * stroke it keeps the drawing from being correct, but it is shown apart from strokes that match no target line.
    */
  enum TurtleLineStatus {
    case CORRECT, EXPECTED_BUT_MISSING, EXISTING_BUT_UNEXPECTED, DUPLICATE
  }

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
      linesOfExpected.zipWithIndex.filterNot(_._1.jump).map { (movement, index) =>
        GradingLine(movement.line, if missing.contains(Segment(movement.start, movement.end)) then
          TurtleLineStatus.EXPECTED_BUT_MISSING else TurtleLineStatus.CORRECT, expectedIndex = Some(index))
      }.toList ++ extra.map(segment => GradingLine(Line(segment.from, segment.to), TurtleLineStatus.EXISTING_BUT_UNEXPECTED))
    } else compareLines(linesOfActual, linesOfExpected, tolerance, gradeJumps)
    lazy val gradingStatus: GradingStatus = {
      val graded = difference.filter(line => gradeJumps || !line.jump)
      if graded.forall(_.status == TurtleLineStatus.CORRECT) then GradingStatus.Correct
      else if graded.exists(_.status == TurtleLineStatus.CORRECT) then GradingStatus.PartiallyCorrect
      else GradingStatus.Incorrect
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

  /** One policy-aware comparison is shared by stored grading and visual feedback. */
  def compare(actual: TurtleGraphic, expected: TurtleGraphic, policy: TurtleDrawingPolicy): TurtleGraphicComparison =
    TurtleGraphicComparison(actual, expected, tolerance = if policy == TurtleDrawingPolicy.Coverage then 0.25 else 1e-7,
      gradeJumps = policy == TurtleDrawingPolicy.Segments, coverage = policy == TurtleDrawingPolicy.Coverage)

  /** Compares the drawings' canonical pieces ([[SegmentArrangement]]), so lines may be split differently at crossings,
    * shared endpoints and collinear joins. Each target piece is drawn once: a further copy is a duplicate. Drawn lines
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
          case Some(index :: rest) => (open.updated(key(piece, movement), rest), results :+ PieceResult(piece, CORRECT, Some(index)))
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
        case (run @ next :: _) :: rest if next.status == result.status && next.expectedIndex == result.expectedIndex =>
          (result :: run) :: rest
        case _ => List(result) :: runs
      }
    }.map { run =>
      GradingLine(Line(arrangement.points(run.head.piece.from), arrangement.points(run.last.piece.to)), run.head.status,
        jump, run.head.expectedIndex)
    }
}
