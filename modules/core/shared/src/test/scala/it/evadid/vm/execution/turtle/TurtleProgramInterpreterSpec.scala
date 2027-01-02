package it.evadid.vm.execution.turtle

import it.evadid.vm.state.ProgramFixtures

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.vm.execution.{ExecutionLimits, ExecutionOutcome}

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.code.controlStructures.{BeIfElse, BeSequence, BeWhile}
import it.evadid.vm.code.others.BeStartProgram
import munit.FunSuite

class TurtleProgramInterpreterSpec extends FunSuite {
  private def run(code: String, limits: ExecutionLimits = ExecutionLimits()) =
    staticTurtleRun(ProgramFixtures.python(code).toBeExpression.expression, limits)

  private def distances(code: String): List[Double] = run(code).completedCommands.map(_.args.head)

  test("comparison and boolean operators decide branches like Python") {
    val conditions = Seq(
      "3 > 2" -> true, "2 > 3" -> false, "2 <= 2" -> true, "3 <= 2" -> false, "2 >= 3" -> false, "3 >= 3" -> true,
      "1 != 2" -> true, "2 != 2" -> false, "1 == 1" -> true, "1 < 2" -> true,
      "True and False" -> false, "True and True" -> true, "False or True" -> true, "False or False" -> false,
      "not False" -> true, "not True" -> false)
    conditions.foreach { (condition, expected) =>
      assertEquals(distances(s"from turtle import *\nif $condition:\n    forward(1)\nelse:\n    forward(2)"), List(if expected then 1.0 else 2.0), condition)
    }
  }

  test("arithmetic follows Python semantics for unary minus, division and floor modulo") {
    assertEquals(distances("from turtle import *\nx = 7\nforward(x % 3)\nforward(-x % 3)\nforward(-x)\nforward(x / 2)\nforward(10 - 2 - 3)\nforward(2 * 3 * 4)"),
      List(1.0, 2.0, -7.0, 3.5, 5.0, 24.0))
  }

  test("division or remainder by zero fails the run but keeps the commands drawn before") {
    val divided = run("from turtle import *\nforward(1)\nforward(1 / 0)\nforward(2)")
    assertEquals(divided.executedTurtleCommandsInOrder, List(TurtleCommand.Forward(1.0)))
    assertEquals(divided.executionStatus, ExecutionOutcome.Failed("Division by zero."))
    assertEquals(run("from turtle import *\nforward(5 % 0)").executionStatus, ExecutionOutcome.Failed("Remainder by zero."))
  }

  test("counting loops bind their variable and unknown names default to zero") {
    assertEquals(distances("from turtle import *\nfor i in range(2, 5):\n    forward(i)"), List(2.0, 3.0, 4.0))
    assertEquals(distances("from turtle import *\nforward(unknown + 4)"), List(4.0))
  }

  test("while loops, recursion and command counts stop at their limits") {
    val endless = run("from turtle import *\nx = 0\nwhile x < 1:\n    forward(1)", ExecutionLimits(maxLoopIterations = 3))
    assertEquals(endless.executionStatus, ExecutionOutcome.LimitExceeded)
    assertEquals(endless.executedTurtleCommandsInOrder.size, 3)
    val recursive = run("from turtle import *\ndef spiral(n):\n    forward(n)\n    spiral(n + 1)\nspiral(1)", ExecutionLimits(maxCallDepth = 4))
    assertEquals(recursive.executedTurtleCommandsInOrder.map(_.args.head), List(1.0, 2.0, 3.0, 4.0))
    assertEquals(recursive.executionStatus, ExecutionOutcome.LimitExceeded)
    val many = run("from turtle import *\nfor _ in range(10):\n    forward(1)", ExecutionLimits(maxCommands = 4))
    assertEquals((many.executedTurtleCommandsInOrder.size, many.executionStatus), (4, ExecutionOutcome.LimitExceeded))
    val steps = run("from turtle import *\nfor _ in range(10):\n    forward(1)", ExecutionLimits(maxSteps = 5))
    assertEquals(steps.executionStatus, ExecutionOutcome.LimitExceeded)
    val cancelled = staticTurtleRun(ProgramFixtures.python("from turtle import *\n\nforward(1)").toBeExpression.expression, isCancelled = () => true)
    assertEquals((cancelled.executedTurtleCommandsInOrder, cancelled.executionStatus), (Nil, ExecutionOutcome.Cancelled))
  }

  test("empty programs, empty conditions and non-finite arguments are handled explicitly") {
    assertEquals(staticTurtleRun(BeStartProgram(None)).completedCommands, Nil)
    val emptyIf = BeIfElse(BeSequence.conditionalBody(Nil), BeSequence.optionalBody(Nil), BeSequence.optionalBody(Nil))
    assertEquals(staticTurtleRun(emptyIf).executionStatus, ExecutionOutcome.Completed)
    val emptyWhile = BeWhile(BeSequence.conditionalBody(Nil), BeSequence.optionalBody(Nil))
    assertEquals(staticTurtleRun(emptyWhile).executionStatus, ExecutionOutcome.Completed)
    assertEquals(run("from turtle import *\nforward(1e308 * 10)").executionStatus, ExecutionOutcome.Failed("A drawing command needs finite numbers."))
    val path = staticPath(ProgramFixtures.python("from turtle import *\n\nforward(10)").toBeExpression.expression)
    assertEquals(path.turtleCommands, List(TurtleCommand.Forward(10.0)))
  }

  test("object operations are rejected by the drawing simulator") {
    val code = "from turtle import *\nclass Box:\n    def __init__(self):\n        self.size = 1\nbox = Box()\nforward(box.size)"
    run(code).executionStatus match {
      case ExecutionOutcome.Failed(message) => assert(message.contains("object operations"), message)
      case other => fail(s"Unexpected $other")
    }
  }

  test("built-in conversions, text values and floor division are evaluated like Python") {
    val cases = Seq("bool(3) + bool(0)" -> 1.0, "int(-2.7)" -> -2.0, "int(2.7)" -> 2.0, "float(\"1.5\")" -> 1.5, "7 // 2" -> 3.0,
      "abs(-2) + max(1, 4) + min(3, 5)" -> 9.0, "int(str(12))" -> 12.0, "float(str(2.5))" -> 2.5)
    val results = cases.map((call, _) => call -> run(s"from turtle import *\nforward($call)").executedTurtleCommandsInOrder.map(_.args))
    assertEquals(results.toList, cases.map((call, value) => call -> List(List(value))).toList)
    assertEquals(run("from turtle import *\nforward(7 // 0)").executionStatus, ExecutionOutcome.Failed("Division by zero."))
    run("from turtle import *\nforward(int(\"ten\"))").executionStatus match {
      case ExecutionOutcome.Failed(message) => assert(message.contains("is not a whole number"), message)
      case other => fail(s"Unexpected $other")
    }
  }
}
