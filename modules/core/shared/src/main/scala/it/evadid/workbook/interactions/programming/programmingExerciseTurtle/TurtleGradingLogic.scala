package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.core.datastructures.geometry.{Line, Point}
import it.evadid.core.datastructures.vectorShapes.svg.TurtleDrawingComparison
import it.evadid.core.datastructures.vectorShapes.svg.TurtleDrawingComparison.Segment
import it.evadid.workbook.abstractions.grading.GradingStatus
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGraphic.{Angle, Movement}

/** One-to-one, direction-independent segment grading; traversal order is irrelevant.
 * Stroke subdivision is deliberately significant (two halves are not one segment).
 */
object TurtleGradingLogic {
  /** DUPLICATE: a stroke drawn again over a target line that an earlier stroke already matched; like an unexpected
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

    /** Target angles retain correct references even when lines are missing or duplicated. */
    lazy val angles: Seq[Angle] = {
      val indices = difference.zipWithIndex.flatMap { (line, index) => line.expectedIndex.map(_ -> index) }.toMap
      expected.renderAngles.filter { angle =>
        gradeJumps || (!linesOfExpected(angle.lineBefore).jump && !linesOfExpected(angle.lineAfter).jump)
      }.map { angle =>
        angle.copy(lineBefore = indices(angle.lineBefore), lineAfter = indices(angle.lineAfter))
      }.toList
    }
  }

  /** One policy-aware comparison is shared by stored grading and visual feedback. */
  def compare(actual: TurtleGraphic, expected: TurtleGraphic, policy: TurtleDrawingPolicy): TurtleGraphicComparison =
    TurtleGraphicComparison(actual, expected, tolerance = if policy == TurtleDrawingPolicy.Coverage then 0.25 else 1e-7,
      gradeJumps = policy == TurtleDrawingPolicy.Segments, coverage = policy == TurtleDrawingPolicy.Coverage)

  def compareLines(actual: Seq[Movement], expected: Seq[Movement], tolerance: Double = 0.1,
                   gradeJumps: Boolean = true): Seq[GradingLine] = {
    require(tolerance.isFinite && tolerance >= 0, "Turtle tolerance must be finite and nonnegative")
    require((actual.iterator ++ expected.iterator).forall { movement =>
      List(movement.start.x, movement.start.y, movement.end.x, movement.end.y).forall(_.isFinite)
    }, "Turtle comparison coordinates must be finite")
    val unmatched = scala.collection.mutable.ListBuffer.from(expected.zipWithIndex.filter { (line, _) => gradeJumps || !line.jump })
    val existing = actual.map { movement =>
      if movement.jump && !gradeJumps then GradingLine(movement.line, TurtleLineStatus.CORRECT, jump = true)
      else {
        val index = unmatched.indexWhere { (target, _) =>
          movement.jump == target.jump && sameLine(movement.line, target.line, tolerance)
        }
        if index < 0 then {
          val repeated = expected.exists(target => movement.jump == target.jump && sameLine(movement.line, target.line, tolerance))
          GradingLine(movement.line, if repeated then TurtleLineStatus.DUPLICATE else TurtleLineStatus.EXISTING_BUT_UNEXPECTED, movement.jump)
        }
        else {
          val (_, expectedIndex) = unmatched.remove(index)
          GradingLine(movement.line, TurtleLineStatus.CORRECT, movement.jump, Some(expectedIndex))
        }
      }
    }
    val missing = unmatched.map { (movement, index) =>
      GradingLine(movement.line, TurtleLineStatus.EXPECTED_BUT_MISSING, movement.jump, Some(index))
    }
    (existing ++ missing).toList
  }

  private def sameLine(a: Line[Double], b: Line[Double], tolerance: Double): Boolean =
    (close(a.start, b.start, tolerance) && close(a.end, b.end, tolerance)) ||
      (close(a.start, b.end, tolerance) && close(a.end, b.start, tolerance))

  private def close(a: Point[Double], b: Point[Double], tolerance: Double): Boolean = {
    val dx = a.x - b.x
    val dy = a.y - b.y
    val dist = math.hypot(dx, dy)
    dist <= tolerance
  }
}
