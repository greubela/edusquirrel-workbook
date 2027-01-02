package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import it.evadid.vm.execution.ProgramEntry
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleDrawingScenes
import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.vm.execution.StaticRuns.*

import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget

import it.evadid.workbook.sync.UpdateImportance

import it.evadid.core.datastructures.language.AppLanguage.Java

import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.state.ProgramFixtures.{drawing, java, python}
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.core.datastructures.geometry.{Line, Point}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene.LineResult
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGradingLogic
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{LineMatching, RecreateShapeGrader, ShapeComparison}
import it.evadid.vm.execution.turtle.TurtleGraphic
import munit.FunSuite
import com.raquo.airstream.state.Var
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.homepage.control.analysis.LocalWorker
import scala.concurrent.duration.*

class TurtleJsxGraphRendererSpec extends UiDomSuite {
  private def reference(state: ProgrammingState) =
    InteractionFormat.referenceOf(InteractionFormat.ProgrammingExerciseFormat, state)

  /** Pen-up travel and repetitions count. */
  private val segments = ShapeComparison(LineMatching.Exact(travel = true, repeats = true))
  /** Repetitions count, pen-up travel does not. */
  private val strokes = ShapeComparison(LineMatching.Exact(repeats = true))
  private val covered = ShapeComparison(LineMatching.Covered())
  private val comparisons = List(segments, strokes, covered)

  private def assessed(commands: Seq[TurtleCommand[Double]], target: TurtleGraphic, policy: ShapeComparison) =
    TurtleDrawingScenes.assess(TurtleGraphic(commands), target, policy).fold(problem => fail(s"cannot compare: $problem"), identity)

  private def coverage(commands: List[TurtleCommand[Double]], target: TurtleGraphic) =
    assessed(commands, target, covered)

  private def shown(scene: Either[TurtleGradingLogic.TurtleDrawingProblem, TurtleScene]) =
    scene.fold(problem => fail(s"cannot show: $problem"), identity)

  test("stored grades and visual line colors agree for every drawing policy") {
    import it.evadid.workbook.abstractions.grading.GradingImportance
    import it.evadid.workbook.abstractions.ExecutionContextInformation
    import scala.concurrent.Future
    import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
    val cases = List(
      ("forward(100)\nright(90)\nforward(100)\nright(270)\nforward(100)", "M0 0 L100 0 L100 100 L200 100"),
      ("forward(5)\nforward(5)", "M0 0 L10 0"),
      ("forward(10)\npenup()\ngoto(10, 5)\ngoto(20, 0)\npendown()\nforward(10)", "M0 0 L10 0 M20 0 L30 0"))
    Future.traverse(cases) { (code, path) =>
      val source = python("from turtle import *\n" + code)
      val target = TurtleGraphic.TurtleGraphicSvgString(path)
      Future.traverse(comparisons) { policy =>
        val visual = assessed(drawing(source), target, policy)
        RecreateShapeGrader(ShapeTarget.Drawing(target), GradingImportance.REQUIRED_TEST, comparison = policy)
          .resultFor(source, ExecutionContextInformation.default).map { saved =>
            assertEquals(visual.verdict.isCorrect, saved.isCorrect, clues(code, policy))
            assertEquals(visual.scene.lines.forall(_.result == LineResult.Correct), saved.isCorrect)
          }
      }
    }
  }

  private def previewAssessment(state: ProgrammingState) =
    LocalWorker.programForms().comparison(state, ProgramEntry.start, TurtleGraphic.TurtleGraphicSvgString("M0,0 L12,0"), ShapeComparison())

  test("previews compare the analysed commands as graders compare the state") {
    val state = python("from turtle import *\n\nforward(12)")
    val target = TurtleGraphic.TurtleGraphicSvgString("M0,0 L12,0")
    val commands = drawing(state)
    comparisons.foreach { policy =>
      val preview = assessed(commands, target, policy)
      val graded = TurtleGradingLogic.assess(state.toBeExpression.startupDrawing, target, policy).map(_.verdict)
      assertEquals(Right(preview.verdict), graded, clues(policy))
    }
  }

  test("preview conversion retains Java drafts it cannot display") {
    import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
    val code = "class Drawing {"
    val state = java(code)
    val fingerprint = reference(state)
    previewAssessment(state).map { assessment =>
      assert(assessment.isLeft)
      assertEquals(reference(state), fingerprint)
      assertEquals(state.toJavaCode, code)
    }
  }

  test("shape preview evaluates complete Java classes through the shared expression tree") {
    val code = "class Drawing { static void main(String[] args) { Turtle.forward(12); } }"
    val state = java(code)
    import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
    for {
      assessment <- previewAssessment(state)
      empty <- previewAssessment(ProgrammingState.fromRaw("class Drawing { static void main(String[] args) {} }", Java))
    } yield {
      assertEquals(assessment.map(_.verdict.isCorrect), Right(true))
      assertEquals(state.toJavaCode, code)
      assertEquals(empty.map(_.verdict.isCorrect), Right(false))
    }
  }

  test("while the program cannot be drawn, the shape preview keeps its last drawing and says why") {
    import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
    val answer = Var[ProgrammingState](python("from turtle import *\n\nforward(12)"))
    val element = CompareShapePreview(pageInfo, answer.signal, TurtleGraphic.TurtleGraphicSvgString("M0,0 L12,0"),
      ShapeComparison(), 20.millis, LocalWorker.programForms()).getDomElement()
    val close = mount(element)
    val root = element.ref

    def status = Option(root.querySelector("[role=status]")).fold("")(_.textContent)

    def board = Option(root.querySelector("[aria-busy]"))

    (for {
      _ <- pollUntil(board.isDefined && status.isEmpty, root.innerHTML)
      drawn = board.get
      _ = answer.set(python("from turtle import *\n\nforward(12)\nforward("))
      _ <- pollUntil(status.nonEmpty, root.innerHTML)
      _ = assert(board.exists(_ eq drawn), "the last drawing stays shown")
      _ = answer.set(python("from turtle import *\n\nforward(12)"))
      _ <- pollUntil(status.isEmpty, root.innerHTML)
      _ = assert(board.exists(_ eq drawn), "the same drawing is current again")
    } yield ()).andThen(_ => close())
  }

  test("a comparison shows the program's own colors only while its button is hovered or focused, and offers it only for them") {
    import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
    val answer = Var[ProgrammingState](python("from turtle import *\n\npencolor(\"red\")\nforward(12)"))
    val element = CompareShapePreview(pageInfo, answer.signal, TurtleGraphic.TurtleGraphicSvgString("M0,0 L12,0"),
      ShapeComparison(), 20.millis, LocalWorker.programForms()).getDomElement()
    val close = mount(element)
    val root = element.ref

    def button = Option(root.querySelector(".turtle-colors-button"))

    def legend = root.querySelectorAll(".turtle-preview__key:not(.turtle-preview__key--own-colors) .turtle-legend__item").length

    def send(name: String): Unit = button.foreach(dispatch(_, name))

    (for {
      _ <- pollUntil(button.isDefined, root.innerHTML)
      _ = assertEquals(legend, 1, "the drawing in its results")
      _ = send("mouseenter")
      _ = assertEquals(legend, 0, "the drawing in its own colors")
      _ = send("mouseleave")
      _ = assertEquals(legend, 1)
      _ = send("focus")
      _ = assertEquals(legend, 0)
      _ = send("blur")
      _ = assertEquals(legend, 1)
      _ = answer.set(python("from turtle import *\n\nforward(12)"))
      _ <- pollUntil(button.isEmpty, root.innerHTML)
    } yield ()).andThen(_ => close())
  }

  test("shape preview assesses supported turtle commands") {
    import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
    previewAssessment(python("from turtle import *\n\nforward(12)")).map { assessment =>
      assert(assessment.exists(shown => shown.verdict.isCorrect && shown.scene.lines.forall(_.result == LineResult.Correct)), assessment.toString)
    }
  }

  private def assertPoint(actual: Point[Double], expected: Point[Double]): Unit = {
    assertEqualsDouble(actual.x, expected.x, 1e-7)
    assertEqualsDouble(actual.y, expected.y, 1e-7)
  }

  private def assertEqualsDouble(actual: Double, expected: Double, tolerance: Double): Unit =
    assert(Math.abs(actual - expected) <= tolerance, s"Expected $expected but got $actual")

  test("graphic rendering uses expected geometry and expected angles") {
    val actual = List(
      TurtleCommand.Forward(10.0),
      TurtleCommand.Right(30.0),
      TurtleCommand.Forward(10.0)
    )
    val expected = TurtleGraphic.TurtleGraphicProgram(List(
      TurtleCommand.Forward(10.0),
      TurtleCommand.Left(90.0),
      TurtleCommand.Forward(10.0)
    ))

    val scene = TurtleScene.buildScene(actual, expected, segments)

    assertEquals(scene.lines.map(_.result), List(LineResult.Correct, LineResult.Unexpected, LineResult.Missing))
    assertEquals(scene.angles.map(_.degrees), List(90.0))
    assertEquals(scene.angles.map(_.lineBefore), List(0))
    assertEquals(scene.angles.map(_.lineAfter), List(2))
  }

  test("turns preserve the expected positions of consecutive lines") {
    val expected = TurtleGraphic.TurtleLineBasedProgram(List(
      Line(Point(0.0, 0.0), Point(100.0, 0.0)),
      Line(Point(100.0, 0.0), Point(100.0, 100.0)),
      Line(Point(100.0, 100.0), Point(200.0, 100.0))
    ))

    val scene = TurtleScene.buildScene(expected.toTurtleProgram.toList, expected, segments)
    val expectedLines = List(
      (Point(0.0, 0.0), Point(100.0, 0.0)),
      (Point(100.0, 0.0), Point(100.0, 100.0)),
      (Point(100.0, 100.0), Point(200.0, 100.0))
    )

    assertEquals(scene.lines.map(_.result), List.fill(3)(LineResult.Correct))
    assertEquals(scene.lines.size, expectedLines.size)
    scene.lines.zip(expectedLines).foreach { case (actual, (start, end)) =>
      assertPoint(actual.start, start)
      assertPoint(actual.end, end)
    }
  }

  test("angle sectors lie between adjacent segments at both corners of a stepped path") {
    // The target's own turns make its angles (a target given as lines has none).
    val expected = TurtleGraphic(List(TurtleCommand.Forward(100.0), TurtleCommand.Right(90.0), TurtleCommand.Forward(100.0),
      TurtleCommand.Left(90.0), TurtleCommand.Forward(100.0)))
    // The actual program misses both turns. Markers must still
    // follow the expected segments, including the two missing ones.
    val actual = List(TurtleCommand.Forward(100.0), TurtleCommand.Forward(100.0))
    val scene = TurtleScene.buildScene(actual, expected, segments)
    val sectors = scene.angles.map(TurtleScene.angleSector(scene, _, 10.0))

    assertPoint(sectors(0).first, Point(90.0, 0.0))
    assertPoint(sectors(0).last, Point(100.0, -10.0))
    assertPoint(sectors(1).first, Point(110.0, -100.0))
    assertPoint(sectors(1).last, Point(100.0, -90.0))
    sectors.foreach(sector => assertEqualsDouble(sector.degrees, 90.0, 1e-7))
  }

  test("non-right-angle sectors use the angle between the lines and retain SVG y conversion") {
    val program = List(
      TurtleCommand.Forward(10.0),
      TurtleCommand.Left(60.0),
      TurtleCommand.Forward(10.0)
    )
    val scene = TurtleScene.buildScene(program, List.empty[TurtleScene.LineToRender[Double]])
    val sector = TurtleScene.angleSector(scene, scene.angles.head, 2.0)

    assertPoint(sector.first, Point(11.0, math.sqrt(3.0)))
    assertPoint(sector.last, Point(8.0, 0.0))
    assertEqualsDouble(sector.degrees, 120.0, 1e-7)
  }

  test("angle rays also follow direction-independent matched segments") {
    import TurtleScene.{RenderedAngle, RenderedLine}
    val vertex = Point(100.0, 100.0)
    val angle = RenderedAngle(vertex, -90.0, 90.0, 0, 1)
    val scene = TurtleScene(List(
      RenderedLine(vertex, Point(100.0, 0.0), LineResult.Correct, false),
      RenderedLine(Point(200.0, 100.0), vertex, LineResult.Correct, false)
    ), List(angle))
    val sector = TurtleScene.angleSector(scene, angle, 10.0)

    assertPoint(sector.first, Point(110.0, -100.0))
    assertPoint(sector.last, Point(100.0, -90.0))
    assertEqualsDouble(sector.degrees, 90.0, 1e-7)
  }

  private def command(name: String, args: Double*): TurtleCommand[Double] = TurtleCommand.fromText(name, args.toList)

  private def graphic(commands: List[TurtleCommand[Double]]): TurtleGraphic =
    TurtleGraphic.TurtleGraphicProgram(commands)

  test("task policies distinguish repetition, pen-up routes and geometric coverage") {
    val target = graphic(List(command("forward", 10)))
    val cases = List(
      (List(command("forward", 10)), List(true, true, true)),
      (List(command("forward", 5), command("forward", 5)), List(true, true, true)),
      (List(command("forward", 10), command("backward", 10)), List(false, false, true)),
      (List(command("penup"), command("forward", 10)), List(false, false, false)),
      (List(command("penup"), command("goto", 0, 0.1), command("pendown"), command("forward", 10)), List(false, false, true)),
      (List.empty[TurtleCommand[Double]], List(false, false, false)),
      (List(command("forward", 11)), List(false, false, false))
    )
    cases.foreach { (commands, expected) =>
      comparisons.zip(expected).foreach { (policy, matches) =>
        val result = assessed(commands, target, policy)
        assertEquals(result.verdict.isCorrect, matches, clue = (commands, policy))
        assertEquals(result.scene.lines.forall(_.result == LineResult.Correct), matches)
      }
    }
    val disconnected = graphic(List(command("forward", 10), command("penup"), command("forward", 10),
      command("pendown"), command("forward", 10)))
    val detour = List(command("forward", 10), command("penup"), command("goto", 10, 5), command("goto", 20, 0),
      command("pendown"), command("forward", 10))
    assertEquals(comparisons.map(policy => assessed(detour, disconnected, policy).verdict.isCorrect),
      List(false, true, true))
  }

  test("drawing policies use the shared bounded circle arc and dot geometry") {
    val drawings = List(List(command("circle", 2)), List(command("arc_left", 2, 90)),
      List(command("arc_right", 2, 90)), List(command("dot", 2)))
    drawings.foreach { commands =>
      val expected = graphic(commands)
      comparisons.foreach { policy =>
        val result = assessed(commands, expected, policy)
        assert(result.verdict.isCorrect, clue = (commands, policy))
        assert(result.scene.lines.nonEmpty)
      }
      val neutral = shown(TurtleDrawingScenes.drawingScene(commands))
      assert(neutral.lines.forall(_.result == LineResult.Neutral))
    }
  }

  test("coverage grading accepts subdivision and repeated drawing; strict matching reports repetitions") {
    val expected = graphic(List(command("forward", 10)))
    val split = List(command("forward", 5), command("forward", 5))
    val repeated = List(command("forward", 10), command("backward", 10), command("forward", 10))
    List(split, repeated).foreach { commands =>
      val result = coverage(commands, expected)
      assert(result.verdict.isCorrect, clue = result)
      val scene = result.scene
      assertEquals(scene.lines.map(_.result), List(LineResult.Correct))
      assertEquals(scene.lines.map(_.jump), List(false))
    }
    assertEquals(TurtleScene.buildScene(split, expected, segments).lines.map(_.result),
      List(LineResult.Correct, LineResult.Correct))
    assertEquals(TurtleScene.buildScene(repeated, expected, segments).lines.map(_.result),
      List(LineResult.Correct, LineResult.Duplicate, LineResult.Duplicate))
  }

  test("coverage grading ignores pen-up movement and accepts reversed strokes") {
    val expected = graphic(List(command("forward", 10)))
    val reversed = List(command("penup"), command("forward", 10), command("pendown"),
      command("backward", 10), command("penup"), command("goto", 50, 50))
    assert(coverage(reversed, expected).verdict.isCorrect)
    val scene = coverage(reversed, expected).scene
    assertEquals(scene.lines.map(_.result), List(LineResult.Correct))
    assertEquals(scene.lines.map(_.jump), List(false))
    assertPoint(scene.lines.head.start, Point(0.0, 0.0))
    assertPoint(scene.lines.head.end, Point(10.0, 0.0))
  }

  test("coverage colors agree with missing and extra geometry") {
    val expected = graphic(List(command("forward", 10), command("right", 90), command("forward", 10)))
    val actual = List(command("forward", 10), command("penup"), command("goto", 30, 30),
      command("pendown"), command("forward", 5))
    val result = coverage(actual, expected)
    assert(!result.verdict.isCorrect)
    val scene = result.scene
    assertEquals(scene.lines.map(_.result), List(LineResult.Correct, LineResult.Missing, LineResult.Unexpected))
    // Scenes are in SVG coordinates (y down); goto takes turtle coordinates (y up).
    assertPoint(scene.lines.last.start, Point(30.0, -30.0))
    assertPoint(scene.lines.last.end, Point(35.0, -30.0))
    assertEquals(scene.angles.map(angle => (angle.lineBefore, angle.lineAfter)), List((0, 1)))
    assertEqualsDouble(TurtleScene.angleSector(scene, scene.angles.head, 2).degrees, 90.0, 1e-7)
  }

  test("coverage retains target angles across subdivisions, reversed strokes and nearby lines") {
    val expected = graphic(List(command("penup"), command("forward", 2), command("pendown"),
      command("forward", 10), command("right", 90), command("forward", 10)))
    val split = List(command("penup"), command("forward", 2), command("pendown"),
      command("forward", 5), command("forward", 5), command("right", 90), command("forward", 5), command("forward", 5))
    // The target turns right, which is downwards: turtle y -10.
    val reversed = List(command("penup"), command("goto", 12, -10), command("pendown"),
      command("goto", 12, 0), command("goto", 2, 0))
    val nearby = List(command("penup"), command("forward", 2), command("pendown"),
      command("forward", 9.9), command("right", 90), command("forward", 10))
    List(split, reversed, nearby).foreach { commands =>
      assert(coverage(commands, expected).verdict.isCorrect)
      val scene = coverage(commands, expected).scene
      assertEquals(scene.lines.map(_.result), List(LineResult.Correct, LineResult.Correct))
      assertEquals(scene.angles.map(angle => (angle.lineBefore, angle.lineAfter)), List((0, 1)))
      assertPoint(scene.angles.head.vertex, Point(12.0, 0.0))
      assertEqualsDouble(TurtleScene.angleSector(scene, scene.angles.head, 2).degrees, 90.0, 1e-7)
    }
  }

  test("idle and ungraded drawings remain neutral and omit jump geometry") {
    val commands = List(command("penup"), command("forward", 2), command("right", 45),
      command("pendown"), command("forward", 10), command("left", 90), command("forward", 10))
    val scene = shown(TurtleDrawingScenes.targetScene(graphic(commands)))
    assertEquals(scene, shown(TurtleDrawingScenes.drawingScene(commands)))
    assertEquals(scene.lines.map(_.result), List(LineResult.Neutral, LineResult.Neutral))
    assertEquals(scene.lines.map(_.jump), List(false, false))
    assertEquals(scene.angles.map(angle => (angle.lineBefore, angle.lineAfter)), List((0, 1)))
    scene.angles.foreach(angle => assert(TurtleScene.angleSector(scene, angle, 2).degrees.isFinite))
  }

  test("coverage scenes preserve clear, reset and home behavior") {
    val clear = List(command("forward", 10), command("right", 90), command("clear"), command("forward", 5))
    val reset = List(command("forward", 10), command("right", 90), command("reset"), command("forward", 5))
    assertPoint(shown(TurtleDrawingScenes.drawingScene(clear)).lines.head.start, Point(10.0, 0.0))
    assertPoint(shown(TurtleDrawingScenes.drawingScene(clear)).lines.head.end, Point(10.0, 5.0))
    assertPoint(shown(TurtleDrawingScenes.drawingScene(reset)).lines.head.start, Point(0.0, 0.0))
    assertPoint(shown(TurtleDrawingScenes.drawingScene(reset)).lines.head.end, Point(5.0, 0.0))
    val home = List(command("forward", 10), command("right", 45), command("home"), command("forward", 5))
    assert(coverage(home, graphic(List(command("forward", 10)))).verdict.isCorrect)
    assertEquals(shown(TurtleDrawingScenes.drawingScene(home)).angles, Nil)
    List(clear, reset).foreach { commands =>
      assert(coverage(commands, graphic(commands)).verdict.isCorrect)
    }
  }

  test("coverage handles empty and zero-only drawings without assigning a success color at rest") {
    val zero = List(command("forward", 0), command("right", 90), command("forward", -0.0))
    val empty = graphic(Nil)
    assert(coverage(zero, empty).verdict.isCorrect)
    assertEquals(shown(TurtleDrawingScenes.targetScene(empty)).lines, Nil)
    assertEquals(coverage(zero, empty).scene.lines, Nil)
    assert(!coverage(List(command("forward", 1)), empty).verdict.isCorrect)
    assertEquals(coverage(List(command("forward", 1)), empty).scene.lines.map(_.result),
      List(LineResult.Unexpected))
  }

  test("renderer scene is a projection of shared core grading and geometry") {
    import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGradingLogic
    import TurtleGradingLogic.{TurtleGraphicComparison, TurtleLineStatus}
    val commands: List[TurtleCommand[Double]] = List(TurtleCommand.PenUp, TurtleCommand.Goto(5.0, 0.0),
      TurtleCommand.PenDown, TurtleCommand.Forward(10.0))
    val actual = TurtleGraphic.TurtleGraphicProgram(commands)
    val expected = TurtleGraphic.TurtleGraphicProgram(List(TurtleCommand.Forward(10.0),
      TurtleCommand.Left(90.0), TurtleCommand.Forward(5.0)))
    for gradeJumps <- List(true, false) do {
      val matching = ShapeComparison(LineMatching.Exact(travel = gradeJumps, repeats = true))
      val comparison = TurtleGraphicComparison(actual, expected, matching)
      val scene = TurtleScene.buildScene(commands, expected, matching)
      assertEquals(scene.lines.size, comparison.difference.size)
      scene.lines.zip(comparison.difference).foreach { (rendered, graded) =>
        assertPoint(rendered.start, graded.line.start)
        assertPoint(rendered.end, graded.line.end)
        assertEquals(rendered.jump, graded.jump)
        val result = graded.status match {
          case TurtleLineStatus.CORRECT => LineResult.Correct
          case TurtleLineStatus.EXPECTED_BUT_MISSING => LineResult.Missing
          case TurtleLineStatus.EXISTING_BUT_UNEXPECTED => LineResult.Unexpected
          case TurtleLineStatus.DUPLICATE => LineResult.Duplicate
          case TurtleLineStatus.WRONG_COLOR => LineResult.WrongColor
        }
        assertEquals(rendered.result, result)
      }
      assertEquals(scene.angles.map(a => (a.lineBefore, a.lineAfter)), comparison.angles.map(a => (a.lineBefore, a.lineAfter)))
    }
  }
}
