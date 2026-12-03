package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.vectorShapes.svg.TurtlePathBuilder
import munit.FunSuite

class SvgToTurtleProgramSpec extends FunSuite {
  private def names(path: String): Seq[String] = SvgToTurtleProgram(path).map(_.name.universalInterpretation())
  private def end(path: String): (Double, Double) = {
    val state = TurtlePathBuilder(Point(0.0, 0.0), SvgToTurtleProgram(path).toList).turtleState
    (math.rint(state.x * 1e6) / 1e6, math.rint(state.y * 1e6) / 1e6)
  }

  test("line, curve and arc commands, absolute and relative, end at their SVG end points") {
    assertEquals(end("M 10 10 h 20 v 15 l -20 0 z"), (10.0, 10.0))
    assertEquals(names("M 10 10 h 20 v 15 l -20 0 z").toSet -- Set("forward", "left", "right", "pen_up", "pen_down"), Set.empty[String])
    assertEquals(end("M0 0 H10 V5"), (10.0, 5.0))
    assertEquals(end("M10 10 h-4 v-6"), (6.0, 4.0))
    assertEquals(end("M0,0 C10,0 10,10 20,10 Q30,10 30,20 T40,30"), (40.0, 30.0))
    assertEquals(end("M0 0 c5 0 5 5 10 5 s5 5 10 5"), (20.0, 10.0))
    assertEquals(end("M0 0 C5 0 5 5 10 5 S15 10 20 10"), (20.0, 10.0))
    assertEquals(end("M0 0 S5 5 10 5"), (10.0, 5.0))
    assertEquals(end("M0 0 q5 0 5 5 t5 5"), (10.0, 10.0))
    assertEquals(end("M0 0 T5 5"), (5.0, 5.0))
    assertEquals(end("M0 0 A10 10 0 0 1 20 0"), (20.0, 0.0))
    assertEquals(end("M0 0 a5 5 0 1 0 10 0"), (10.0, 0.0))
  }

  test("curves pass through their control points as line segments; turns take the shorter way") {
    assertEquals(names("M0,0 C10,0 10,10 20,10 Q30,10 30,20 T40,30").count(_ == "forward"), 7)
    assert(names("M0 0 A10 10 0 0 1 20 0").count(_ == "forward") > 2)
    val turns = SvgToTurtleProgram("M0 0 L-10 -1 L0 0").filter(c => Set("left", "right")(c.name.universalInterpretation())).flatMap(_.args)
    assert(turns.nonEmpty && turns.forall(angle => angle >= 0 && angle <= 180), clues(turns))
  }

  test("compact syntax with exponents, repeated arguments and several subpaths") {
    assertEquals(end("m1e1-5 5 0 0 5m10,10l5,0"), (30.0, 10.0))
    assertEquals(names("m1e1-5 5 0 0 5m10,10l5,0").count(_ == "pen_up"), 2)
    assertEquals(names("m1e1-5 5 0 0 5m10,10l5,0").count(_ == "pen_down"), 2)
  }

  test("degenerate and undersized arcs still reach their end point") {
    assertEquals(end("M0 0 A0 5 0 0 1 10 0"), (10.0, 0.0))
    assertEquals(end("M0 0 A5 5 0 0 1 0 0"), (0.0, 0.0))
    assertEquals(end("M0 0 A1 1 30 0 0 20 0"), (20.0, 0.0))
    assertEquals(end("M0 0 A10 5 0 1 1 20 0"), (20.0, 0.0))
  }

  test("malformed path data is rejected with a reason") {
    val messages = Seq("10 10", "M0", "M0 0 L1", "M0 0 H", "M0 0 V", "M0 0 C1 2 3", "M0 0 S1 2", "M0 0 Q1 2", "M0 0 T1",
      "M0 0 A1 1 0 0", "M0 0 A1 1 0 2 0 5 5", "M0 0 X5", "M0 0 L1 1 #").map { path =>
      intercept[IllegalArgumentException](SvgToTurtleProgram(path)).getMessage
    }
    assert(messages.head.contains("must begin with a command"), messages.head)
    assert(messages(5).contains("Cubic curve"), messages(5))
  }
}
