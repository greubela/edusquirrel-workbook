package it.evadid.vm.conversion.binding

import it.evadid.vm.state.ProgramFixtures

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.vm.execution.turtle.TurtleCommand
import munit.FunSuite
import it.evadid.vm.execution.ExecutionOutcome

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
      val original = ProgramFixtures.python(s"from turtle import *\n\nn = 4\nfor i in $range:\n    forward(i)\n").toBeExpression
      val rendered = original.toPythonCode
      val restored = ProgramFixtures.python(rendered).toBeExpression
      Seq(original, restored).foreach { state =>
        val run = state.startupTurtleRun
        assertEquals(run.executionStatus, ExecutionOutcome.Completed, s"$range\n$rendered")
        val distances = run.completedCommands.collect { case TurtleCommand.Forward(distance) => distance }
        assertEquals(distances, expected, s"$range\n$rendered")
      }
    }
  }
}
