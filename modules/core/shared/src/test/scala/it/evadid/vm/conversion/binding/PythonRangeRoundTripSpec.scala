package it.evadid.vm.conversion.binding

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite
import it.evadid.vm.simulation.turtle.TurtleExecutionStatus

class PythonRangeRoundTripSpec extends FunSuite {
  test("dynamic exclusive bounds keep the same iterations when printed and parsed again") {
    val ranges = Seq(
      "range(n)" -> Seq(0.0, 1.0, 2.0, 3.0),
      "range(0, n)" -> Seq(0.0, 1.0, 2.0, 3.0),
      "range(1, n)" -> Seq(1.0, 2.0, 3.0),
      "range(n, 0, -1)" -> Seq(4.0, 3.0, 2.0, 1.0),
      "range(n, n - 2, -1)" -> Seq(4.0, 3.0),
      "range(1, n - 1)" -> Seq(1.0, 2.0),
      "range(n, n + 1)" -> Seq(4.0),
      "range(n, n + 1, -1)" -> Seq.empty[Double])
    ranges.foreach { (range, expected) =>
      val original = ProgrammingState.fromRaw(s"n = 4\nfor i in $range:\n    forward(i)\n", Python, KnownDependencies.libraries).toBeExpression
      val rendered = original.toPythonCode
      val restored = ProgrammingState.fromRaw(rendered, Python, KnownDependencies.libraries).toBeExpression
      Seq(original, restored).foreach { state =>
        val run = state.turtleCommandExecutionInfo
        assertEquals(run.executionStatus, TurtleExecutionStatus.Completed, s"$range\n$rendered")
        val distances = run.completedCommands.collect { case TurtleCommand.Forward(distance) => distance }
        assertEquals(distances, expected, s"$range\n$rendered")
      }
    }
  }
}
