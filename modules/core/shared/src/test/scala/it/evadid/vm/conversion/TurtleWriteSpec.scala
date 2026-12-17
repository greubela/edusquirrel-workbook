package it.evadid.vm.conversion

import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGraphic
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

/** `write` puts a text or number at the turtle's position without moving it or drawing a stroke. */
class TurtleWriteSpec extends FunSuite {
  private val program = "from turtle import *\n\nforward(10)\nfor i in range(2):\n    write(i)\nwrite(\"Ende\")\nleft(90)\nforward(5)\n"

  private def python(source: String) = ProgrammingState.fromRaw(source, Python, KnownDependencies.libraries)

  private def commands(state: ProgrammingState): Seq[TurtleCommand[Double]] = state.toBeExpression.turtleCommandExecutionInfo.completedCommands

  test("written numbers and texts appear at the turtle's position") {
    val graphic = TurtleGraphic(commands(python(program)))
    assertEquals(graphic.renderLabels, Seq(TurtleGraphic.Label(Point(10.0, 0.0), "0"), TurtleGraphic.Label(Point(10.0, 0.0), "1"),
      TurtleGraphic.Label(Point(10.0, 0.0), "Ende")))
  }

  test("writing neither moves the turtle nor draws") {
    val drawn = TurtleGraphic(commands(python(program))).renderLines
    val withoutWriting = TurtleGraphic(commands(python("from turtle import *\n\nforward(10)\nleft(90)\nforward(5)\n"))).renderLines
    assertEquals(drawn, withoutWriting)
  }

  test("a program that writes converts to Java and writes the same there") {
    val toJava = ProgrammingStateConverter.convertToLanguage(python(program), Java)
    assert(!toJava.losesFunctionality, toJava.messages)
    val java = toJava.toOption.get
    assertEquals(commands(java), commands(python(program)))
  }
}
