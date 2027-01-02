package it.evadid.workbook.interactions.programming

import it.evadid.vm.state.ProgramFixtures

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget

import it.evadid.workbook.sync.UpdateImportance

import it.evadid.core.datastructures.geometry.{Line, Point}
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGradingLogic
import it.evadid.vm.execution.turtle.TurtleGraphic
import TurtleGraphic.Movement
import TurtleGradingLogic.{GradingLine, TurtleGraphicComparison, TurtleLineStatus}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{LineMatching, ShapeComparison}
import TurtleLineStatus.*
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader
import it.evadid.workbook.abstractions.ExecutionContextInformation
import scala.concurrent.ExecutionContext.Implicits.global
import munit.FunSuite
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.abstractions.grading.GradingImportance.REQUIRED_TEST

class TurtleGradingLogicSpec extends FunSuite {
  private def cmd(name: String, args: Double*): TurtleCommand[Double] = TurtleCommand.fromText(name, args.toList)

  private def graphic(commands: TurtleCommand[Double]*): TurtleGraphic = TurtleGraphic.TurtleGraphicProgram(commands.toList)

  private val stroke = Movement(Point(0.0, 0.0), Point(10.0, 0.0))

  /** Every piece once, pen-up travel included. */
  private val strict: LineMatching.Exact = LineMatching.Exact(travel = true, repeats = true)

  private def compare(actual: Seq[Movement], expected: Seq[Movement], tolerance: Double = LineMatching.exactTolerance) =
    TurtleGradingLogic.compareLines(actual, expected, strict.copy(tolerance = tolerance), colors = true)

  private val comparisons = List(ShapeComparison(), ShapeComparison(strict), ShapeComparison(LineMatching.Covered()))

  test("comparison reads the expected graphic and retains missing geometry and angle references") {
    val comparison = TurtleGraphicComparison(graphic(cmd("forward", 10)), graphic(cmd("forward", 10), cmd("right", 90), cmd("forward", 5)))
    assertEquals(comparison.linesOfActual.size, 1)
    assertEquals(comparison.linesOfExpected.size, 2)
    assertEquals(comparison.difference.map(_.status), List(CORRECT, EXPECTED_BUT_MISSING))
    assertEquals(comparison.angles.map(a => (a.lineBefore, a.lineAfter)), List((0, 1)))
  }

  test("direction and traversal order do not affect one-to-one matching") {
    val other = Movement(Point(20.0, 0.0), Point(30.0, 0.0))
    val actual = List(other.copy(start = other.end, end = other.start), stroke.copy(start = stroke.end, end = stroke.start))
    val difference = compare(actual, List(stroke, other))
    assertEquals(difference.map(_.status), List(CORRECT, CORRECT))
    assertEquals(difference.map(_.expectedIndex), List(Some(1), Some(0)))
  }

  test("each expected occurrence is consumed once; further copies are duplicates only where repeats count") {
    val difference = compare(List(stroke, stroke, stroke), List(stroke, stroke))
    assertEquals(difference.map(_.status), List(CORRECT, CORRECT, DUPLICATE))
    assertEquals(difference.map(_.expectedIndex), List(Some(0), Some(1), None))
    val repeated = TurtleGradingLogic.compareLines(List(stroke, stroke, stroke), List(stroke, stroke), LineMatching.Exact(), colors = true)
    assertEquals(repeated.map(_.status), List(CORRECT, CORRECT, CORRECT))
    assertEquals(repeated.map(_.expectedIndex), List(Some(0), Some(1), Some(0)))
  }

  test("strict comparison distinguishes pen-up travel from a drawn stroke in both directions") {
    for (actual, expected) <- List((stroke.copy(jump = true), stroke), (stroke, stroke.copy(jump = true))) do {
      val difference = compare(List(actual), List(expected))
      assertEquals(difference.map(_.status), List(EXISTING_BUT_UNEXPECTED, EXPECTED_BUT_MISSING))
      assertEquals(difference.map(_.jump), List(actual.jump, expected.jump))
    }
  }

  test("stitch comparison accepts alternate travel but travel cannot satisfy a missing stroke") {
    val expected = graphic(cmd("penup"), cmd("goto", 10, 0), cmd("pendown"), cmd("forward", 10))
    val actual = graphic(cmd("penup"), cmd("goto", 0, 10), cmd("goto", 10, 0), cmd("pendown"), cmd("forward", 10))
    val result = TurtleGraphicComparison(actual, expected)
    assert(result.difference.forall(_.status == CORRECT))
    assertEquals(result.angles, Nil)
    val penUpOnly = graphic(cmd("penup"), cmd("goto", 10, 0), cmd("forward", 10))
    assertEquals(TurtleGraphicComparison(penUpOnly, expected).difference.count(_.status == EXPECTED_BUT_MISSING), 1)
  }

  test("tolerance is inclusive and applies to both endpoints; invalid tolerances are rejected") {
    val nearby = stroke.copy(start = Point(0.25, 0.0), end = Point(10.0, 0.25))
    assertEquals(compare(List(nearby), List(stroke), tolerance = 0.25).map(_.status), List(CORRECT))
    assertEquals(compare(List(nearby), List(stroke), tolerance = 0.2).map(_.status), List(EXISTING_BUT_UNEXPECTED, EXPECTED_BUT_MISSING))
    // The diagonal's start is farther than the tolerance from the stroke's start but within it of the stroke itself:
    // it covers the stroke from there on.
    val diagonal = stroke.copy(start = Point(0.25, 0.25))
    assertEquals(compare(List(diagonal), List(stroke), tolerance = 0.25).map(_.status), List(CORRECT, EXPECTED_BUT_MISSING))
    assertEquals(compare(List(stroke), List(stroke), tolerance = 0).map(_.status), List(CORRECT))
    for invalid <- List(-1.0, Double.NaN, Double.PositiveInfinity) do {
      assertEquals(TurtleGradingLogic.assess(graphic(), graphic(), ShapeComparison(LineMatching.Covered(invalid))).left.toOption,
        Some(TurtleGradingLogic.TurtleDrawingProblem.TooLarge))
      assertEquals(TurtleGradingLogic.assess(graphic(), graphic(), ShapeComparison(strict.copy(tolerance = invalid))).left.toOption,
        Some(TurtleGradingLogic.TurtleDrawingProblem.TooLarge))
      intercept[IllegalArgumentException](compare(Nil, Nil, invalid))
    }
  }

  test("duplicate expected strokes keep distinct angle references") {
    val expected = graphic(cmd("forward", 10), cmd("backward", 10), cmd("left", 90), cmd("forward", 10))
    val comparison = TurtleGraphicComparison(graphic(cmd("forward", 10)), expected, ShapeComparison(strict))
    assertEquals(comparison.difference.map(_.expectedIndex), List(Some(0), Some(1), Some(2)))
    assertEquals(comparison.angles.map(a => (a.lineBefore, a.lineAfter)), List((1, 2)))
  }

  test("empty, unexpected-only and missing-only comparisons retain deterministic order") {
    assertEquals(compare(Nil, Nil), Nil)
    assertEquals(compare(List(stroke), Nil).map(_.status), List(EXISTING_BUT_UNEXPECTED))
    assertEquals(compare(Nil, List(stroke)).map(_.status), List(EXPECTED_BUT_MISSING))
  }

  test("nonfinite explicit target geometry is rejected before it reaches a renderer") {
    intercept[IllegalArgumentException](compare(List(stroke), List(stroke.copy(end = Point(Double.NaN, 0.0)))))
  }

  test("lines split differently at crossings and collinear joins match; missing and repeated pieces are reported") {
    def line(x1: Double, y1: Double, x2: Double, y2: Double) = Movement(Point(x1, y1), Point(x2, y2))

    // Two diagonals crossing at (5, 5) and a horizontal line through the crossing, drawn in two parts joined at (12, 5).
    val target = List(line(0, 0, 10, 10), line(0, 10, 10, 0), line(0, 5, 12, 5), line(12, 5, 20, 5))
    // The first diagonal is split at the crossing, the horizontal line is joined at another point and reversed.
    val split = List(line(0, 0, 5, 5), line(10, 10, 5, 5), line(10, 0, 0, 10), line(20, 5, 7, 5), line(0, 5, 7, 5))
    val accepted = compare(split, target, tolerance = 1e-7)
    assert(accepted.forall(_.status == CORRECT), accepted)
    assertEquals(accepted.flatMap(_.expectedIndex).distinct.sorted, List(0, 1, 2, 3))
    val incomplete = compare(split.patch(1, Nil, 1) :+ split.head, target, tolerance = 1e-7)
    assertEquals(incomplete.filterNot(_.status == CORRECT), List(
      GradingLine(Line(Point(0.0, 0.0), Point(5.0, 5.0)), DUPLICATE),
      GradingLine(Line(Point(5.0, 5.0), Point(10.0, 10.0)), EXPECTED_BUT_MISSING, expectedIndex = Some(0))))
    // Target angles refer to the piece of their movement at the vertex.
    val halves = TurtleGraphicComparison(graphic(cmd("forward", 5), cmd("forward", 5), cmd("right", 90), cmd("forward", 10)),
      graphic(cmd("forward", 10), cmd("right", 90), cmd("forward", 10)))
    assertEquals(halves.verdict, Verdict.Correct)
    assertEquals(halves.difference.map(_.expectedIndex), List(Some(0), Some(0), Some(1)))
    assertEquals(halves.angles.map(a => (a.lineBefore, a.lineAfter)), List((1, 2)))
  }

  test("the recreate-shape grader compares the drawing of the program's startup run") {
    val state = ProgramFixtures.python("from turtle import *\n\nforward(10)")
    val target = graphic(cmd("forward", 10))
    val drawn = state.toBeExpression.startupDrawing
    val strokes = TurtleGradingLogic.assess(drawn, target, ShapeComparison()).toOption.map(_.verdict)
    RecreateShapeGrader(ShapeTarget.Drawing(target), REQUIRED_TEST).resultFor(state, ExecutionContextInformation.default)
      .map(result => assertEquals(result.verdict, strokes))
  }

  test("a free drawing passes once the turtle draws a line, has no target and shows only its own drawing") {
    import it.evadid.workbook.elements.{ContentView, DrawingSource, ProgramSource}
    def free(drawn: TurtleGraphic) = TurtleGradingLogic.freeVerdict(drawn)
    assertEquals(free(graphic()), Verdict.Incorrect)
    assertEquals(free(graphic(cmd("forward", 10))), Verdict.Correct)
    assertEquals(free(graphic(TurtleCommand.PenUp, cmd("forward", 10))), Verdict.Incorrect)
    val exercise = ProgrammingExercise.freeDrawing(ElementId("design"))
    assertEquals(exercise.shapeGraders, Nil)
    assertEquals(exercise.overviewPreviews.map(_.view), Seq(ContentView.Drawing(DrawingSource.DrawnBy(ProgramSource.OwnAnswer))))
  }

  test("drawings are compared only within the limits; beyond them the problem is the verdict's reason") {
    import TurtleGradingLogic.TurtleDrawingProblem.*
    val target = graphic(cmd("forward", 10))

    def problem(commands: Seq[TurtleCommand[Double]], expected: TurtleGraphic = target) =
      comparisons.map(comparison =>
        TurtleGradingLogic.assess(TurtleGraphic.TurtleGraphicProgram(commands.toList), expected, comparison).left.toOption).distinct

    val decorated = List(cmd("receive_go"), cmd("pensize", 2), TurtleCommand.fromText[Double]("color", Nil, List("blue")),
      cmd("do_wait", 0), cmd("forward", 10))
    assertEquals(problem(decorated), List(None))
    val uncomparable = List(cmd("forward"), cmd("forward", 1, 2), cmd("penup", 1), cmd("goto", 1), cmd("circle"),
      cmd("unknown"), cmd("running_stitch", 10), TurtleCommand.fromText("forward", List(1.0), List("extra"))) ++
      List(Double.NaN, Double.PositiveInfinity, Double.NegativeInfinity).map(cmd("forward", _))
    uncomparable.foreach(command => assertEquals(problem(List(command)), List(Some(NotComparable)), command))
    assertEquals(problem(Nil, graphic(cmd("unknown"))), List(Some(NotComparable)))

    val overflow = List(cmd("forward", Double.MaxValue), cmd("forward", Double.MaxValue), cmd("reset"))
    assertEquals(problem(overflow), List(Some(OutsideDisplayRange)))
    assertEquals(problem(List(cmd("goto", Double.MaxValue, 0))), List(Some(OutsideDisplayRange)))
    assertEquals(problem(List(cmd("arc_left", 2, 1e9))), List(Some(TooLarge)))
    assertEquals(problem(List.fill(10001)(cmd("forward", 0))), List(Some(TooLarge)))
    // A dot costs the lines of its outline, so a grid of 400 dots is within the limits.
    val dots = List.tabulate(20, 20)((x, y) => List(cmd("goto", x * 20, y * 20), cmd("pendown"), cmd("dot", 15), cmd("penup")))
    assert(TurtleGradingLogic.checked(TurtleGraphic.TurtleGraphicProgram(dots.flatten.flatten)).isRight)
    val dense = List.fill(2001)(cmd("forward", 1))
    assertEquals(comparisons.map(comparison =>
      TurtleGradingLogic.assess(TurtleGraphic.TurtleGraphicProgram(dense), TurtleGraphic.TurtleGraphicProgram(dense), comparison)
        .left.toOption), comparisons.map(_ => Some(TooLarge)))

    // Coverage samples each line at half its tolerance.
    def coverage(drawn: Seq[TurtleCommand[Double]], expected: Seq[TurtleCommand[Double]]) =
      TurtleGradingLogic.assess(TurtleGraphic.TurtleGraphicProgram(drawn.toList), TurtleGraphic.TurtleGraphicProgram(expected.toList),
        ShapeComparison(LineMatching.Covered())).map(_.verdict)

    val withinBudget = List(cmd("forward", 2499.875))
    assertEquals(coverage(withinBudget, withinBudget), Right(Verdict.Correct))
    assertEquals(coverage(List(cmd("forward", 2500)), withinBudget), Left(TooLarge))
    assertEquals(coverage(withinBudget, List(cmd("forward", 2500))), Left(TooLarge))
    val manySegments = List.fill(1001)(cmd("forward", 0.001))
    assertEquals(coverage(manySegments, manySegments), Left(TooLarge))
    RecreateShapeGrader(ShapeTarget.Drawing(graphic(cmd("unknown"))), REQUIRED_TEST)
      .resultFor(ProgramFixtures.python("from turtle import *\n\nforward(10)"), ExecutionContextInformation.default)
      .map(result => assertEquals(result.verdict, Some(Verdict.Incorrect), "what cannot be compared is incorrect"))
  }

  test("coverage counts a target line as covered within its absolute tolerance") {
    def shifted(offset: Double) = TurtleGradingLogic.assess(
      graphic(cmd("penup"), cmd("goto", 0, offset), cmd("pendown"), cmd("forward", 10)), graphic(cmd("forward", 10)),
      ShapeComparison(LineMatching.Covered())).map(_.verdict)

    assertEquals(LineMatching.coverageTolerance, 0.25)
    assertEquals(shifted(0.25), Right(Verdict.Correct))
    assertNotEquals(shifted(0.251), Right(Verdict.Correct))
  }

  test("colours count only where the comparison checks them and the target sets one; one colour has one meaning however it is written") {
    def color(name: String) = TurtleCommand.Color(name)
    // The first side may have any colour; the second must be red.
    val target = graphic(cmd("forward", 10), cmd("left", 90), color("red"), cmd("forward", 10))
    val colors = ShapeComparison(colors = true)
    def statuses(actual: TurtleGraphic, comparison: ShapeComparison = colors) =
      TurtleGraphicComparison(actual, target, comparison).difference.map(_.status)
    val uncolored = graphic(cmd("forward", 10), cmd("left", 90), cmd("forward", 10))

    assertEquals(statuses(graphic(color("blue"), cmd("forward", 10), cmd("left", 90), color("#ff0000"), cmd("forward", 10))),
      List(CORRECT, CORRECT))
    assertEquals(statuses(uncolored), List(CORRECT, WRONG_COLOR))
    assertEquals(statuses(uncolored, ShapeComparison()), List(CORRECT, CORRECT))
    assertEquals(TurtleGradingLogic.assess(graphic(color("green"), cmd("forward", 10), cmd("left", 90), cmd("forward", 10)),
      target, colors).map(_.verdict), Right(Verdict.PartiallyCorrect))
    assertEquals(TurtleGradingLogic.assess(graphic(cmd("forward", 10), cmd("left", 90), color("rgb(255,0,0)"), cmd("forward", 5),
      color("blue"), cmd("forward", 5)), target, ShapeComparison(LineMatching.Covered(), colors = true)).map(_.difference.map(_.status)),
      Right(List(CORRECT, WRONG_COLOR)))
  }
}
