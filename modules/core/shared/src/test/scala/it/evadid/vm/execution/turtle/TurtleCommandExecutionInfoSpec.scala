package it.evadid.vm.execution.turtle

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.vm.execution.{ExecutionLimits, ExecutionOutcome}

import it.evadid.vm.conversion.intrinsics.TurtleIntrinsics
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.state.ProgramFixtures.{java, javaMain, python}
import it.evadid.vm.naming.{BeEntityName, NamingStyle}
import it.evadid.core.datastructures.language.AppLanguage.{English, German}
import munit.FunSuite

class TurtleCommandExecutionInfoSpec extends FunSuite {
  private def expression(code: String) = python(code).toBeExpression.expression

  private def analyze(code: String, limits: ExecutionLimits = ExecutionLimits()) =
    staticTurtleRun(expression(code), limits)

  private def forward(distance: Double): TurtleCommand[Double] = TurtleCommand.Forward(distance)

  test("source occurrences and executed frequencies retain their distinct parameter semantics") {
    val result = analyze("from turtle import *\nfor i in range(3):\n    forward(i * 10)\nforward(10)")
    assertEquals(result.executionStatus, ExecutionOutcome.Completed)
    assertEquals(result.executedTurtleCommandsInOrder, List(0.0, 10.0, 20.0, 10.0).map(forward))
    assertEquals(result.turtleCommandSitesInCodeOrder.size, 2)
    assertEquals(result.nrOfCommandExecuted(forward(10)), 2)
    assertEquals(result.nrOfCommandExecutedIgnoreParameter(forward(123)), 4)
    assertEquals(result.nrOfCommandInCodeIgnoreParameter(forward(123)), 2)
    assertEquals(result.nrOfLiteralCommandInCode(forward(10)), 1)
    assertEquals(result.nrOfUnresolvedCommandSitesInCode(forward(10)), 1)
    assert(result.turtleCommandSitesInCodeOrder.head.argumentExpressions.nonEmpty)
    assertEquals(result.turtleCommandSitesInCodeOrder.head.literalCommand, None)
  }

  test("both branches and never-called definitions count once in source order") {
    val result = analyze(
      """from turtle import *
        |def unused():
        |    forward(99)
        |if True:
        |    forward(10)
        |else:
        |    forward(20)
        |forward(10)
        |""".stripMargin)
    assertEquals(result.completedCommands, List(forward(10), forward(10)))
    assertEquals(result.turtleCommandSitesInCodeOrder.flatMap(_.literalCommand),
      List(forward(99), forward(10), forward(20), forward(10)))
    val paths = result.turtleCommandSitesInCodeOrder.map(_.path)
    assertEquals(paths.distinct.size, 4, "identical commands remain separate occurrences")
    assertEquals(result.nrOfCommandInCodeIgnoreParameter(forward(0)), 4)
    assertEquals(result.nrOfLiteralCommandInCode(forward(10)), 2)
    assertEquals(result.nrOfCommandExecuted(forward(99)), 0)
  }

  test("function calls do not expand source bodies or count helpers as drawing commands") {
    val result = analyze("from turtle import *\ndef draw(n):\n    forward(n)\ndraw(10)\ndraw(20)")
    assertEquals(result.completedCommands, List(forward(10), forward(20)))
    assertEquals(result.turtleCommandSitesInCodeOrder.size, 1)
    assertEquals(result.nrOfUnresolvedCommandSitesInCode(forward(0)), 1)
    assertEquals(result.nrOfLiteralCommandInCode(forward(10)), 0)
  }

  test("loop bodies with zero iterations remain visible in static analysis") {
    val result = analyze("from turtle import *\nfor _ in range(0):\n    forward(10)\nwhile False:\n    forward(20)")
    assertEquals(result.completedCommands, Nil)
    assertEquals(result.turtleCommandSitesInCodeOrder.flatMap(_.literalCommand), List(forward(10), forward(20)))
  }

  test("aliases share canonical identities in source and execution") {
    val result = analyze("from turtle import *\nrt(90)\nright(45)\npenup()\nup()\npendown()")
    val right: TurtleCommand[Double] = TurtleCommand.Right(0.0)
    val penUp: TurtleCommand[Double] = TurtleCommand.PenUp
    assertEquals(result.nrOfCommandExecutedIgnoreParameter(right), 2)
    assertEquals(result.nrOfCommandInCodeIgnoreParameter(right), 2)
    assertEquals(result.nrOfCommandInCodeIgnoreParameter(penUp), 2)
    assertEquals(result.nrOfLiteralCommandInCode(penUp), 2)
    assertEquals(result.nrOfLiteralCommandInCode(TurtleCommand.Right(90.0)), 1)
  }

  test("circle and name-only queries use the typed command identity") {
    val result = analyze("from turtle import *\ncircle(10, 90)\ncircle(20)")
    val arc: TurtleCommand[Double] = TurtleCommand.Circle(10.0, Some(90.0))
    assertEquals(result.nrOfCommandExecuted(arc), 1)
    assertEquals(result.nrOfLiteralCommandInCode(arc), 1)
    assertEquals(result.nrOfCommandInCodeIgnoreParameter(arc), 2)
    assertEquals(result.nrOfCommandExecutedIgnoreParameter(BeEntityName.fromCodeString("circle")), 2)
    assertEquals(result.nrOfCommandInCodeIgnoreParameter(BeEntityName.fromCodeString("circle")), 2)
  }

  test("canonical alias values retain entity-name formatting and language-map transformations") {
    val name = TurtleIntrinsics.canonical(BeEntityName.fromLiteral("pu"))
    assertEquals(name, TurtleCommand.PenUp.name)
    assertEquals(name.getNameIn(English, NamingStyle.CamelCase), "penUp")
    assertEquals(name.getNameIn(German, NamingStyle.SnakeCase), "pen_up")
    assertEquals(name.asLanguageMap(NamingStyle.CamelCase).getInLanguage(German), "penUp")
    val unknown = BeEntityName.fromLiteral("custom-operation")
    assertEquals(TurtleIntrinsics.canonical(unknown), unknown)
  }

  test("textual parameters retain exact matching") {
    val result = analyze("from turtle import *\ncolor('red')\ncolor('blue')\ncolor('red')")
    val red: TurtleCommand[Double] = TurtleCommand.Color("red")
    assertEquals(result.nrOfCommandExecuted(red), 2)
    assertEquals(result.nrOfLiteralCommandInCode(red), 2)
    assertEquals(result.nrOfCommandExecutedIgnoreParameter(red), 3)
  }

  test("arithmetic source expressions are not silently treated as literal arguments") {
    val result = analyze("from turtle import *\nforward(5 + 5)")
    assertEquals(result.nrOfCommandExecuted(forward(10)), 1)
    assertEquals(result.nrOfLiteralCommandInCode(forward(10)), 0)
    assertEquals(result.nrOfUnresolvedCommandSitesInCode(forward(10)), 1)
  }

  test("static analysis can inspect a nonterminating program without running it") {
    val sites = TurtleProgramAnalysis.commandSites(expression("from turtle import *\nwhile True:\n    forward(10)"))
    assertEquals(sites.flatMap(_.literalCommand), List(forward(10)))
  }

  test("an exhausted while guard reports partial execution instead of successful completion") {
    val result = analyze("from turtle import *\nwhile True:\n    forward(10)", ExecutionLimits(maxLoopIterations = 2))
    assertEquals(result.executionStatus, ExecutionOutcome.LimitExceeded)
    assertEquals(result.executedTurtleCommandsInOrder, List(forward(10), forward(10)))
    assertEquals(result.nrOfCommandExecuted(forward(10)), 2)
    assertEquals(result.nrOfLiteralCommandInCode(forward(10)), 1)
    intercept[IllegalArgumentException](result.completedCommands)
  }

  test("a finite while loop completing exactly at the guard remains completed") {
    val result = analyze("from turtle import *\nn = 0\nwhile n < 2:\n    forward(10)\n    n = n + 1", ExecutionLimits(maxLoopIterations = 2))
    assertEquals(result.executionStatus, ExecutionOutcome.Completed)
    assertEquals(result.completedCommands, List(forward(10), forward(10)))
  }

  test("command limits preserve partial commands and do not reject exact completion") {
    val limited = analyze("from turtle import *\nforward(1)\nforward(2)", ExecutionLimits(maxCommands = 1))
    assertEquals(limited.executionStatus, ExecutionOutcome.LimitExceeded)
    assertEquals(limited.executedTurtleCommandsInOrder, List(forward(1)))
    assertEquals(limited.turtleCommandSitesInCodeOrder.size, 2)
    assertEquals(analyze("from turtle import *\nforward(1)", ExecutionLimits(maxCommands = 1)).completedCommands, List(forward(1)))
    assertEquals(analyze("from turtle import *\nforward(1)", ExecutionLimits(maxCommands = 0)).executionStatus, ExecutionOutcome.LimitExceeded)
  }

  test("large repeats and empty recursive calls terminate at execution limits") {
    val repeat = analyze("from turtle import *\nfor _ in range(2147483647):\n    forward(1)", ExecutionLimits(maxSteps = 10))
    assertEquals(repeat.executionStatus, ExecutionOutcome.LimitExceeded)
    val recursive = analyze("def recurse():\n    recurse()\nrecurse()", ExecutionLimits(maxCallDepth = 4))
    assertEquals(recursive.executionStatus, ExecutionOutcome.LimitExceeded)
    assertEquals(recursive.executedTurtleCommandsInOrder, Nil)
    assertEquals(recursive.turtleCommandSitesInCodeOrder, Nil)
  }

  test("cancelled runs still expose their source occurrences") {
    val result = staticTurtleRun(expression("from turtle import *\nforward(10)"), isCancelled = () => true)
    assertEquals(result.executionStatus, ExecutionOutcome.Cancelled)
    assertEquals(result.executedTurtleCommandsInOrder, Nil)
    assertEquals(result.nrOfLiteralCommandInCode(forward(10)), 1)
    intercept[IllegalArgumentException](result.completedCommands)
  }

  test("nonfinite drawing parameters fail without erasing earlier commands") {
    val result = analyze("from turtle import *\nforward(1)\nforward(1e309)")
    assert(result.executionStatus.isInstanceOf[ExecutionOutcome.Failed])
    assertEquals(result.executedTurtleCommandsInOrder, List(forward(1)))
    intercept[IllegalArgumentException](result.completedCommands)
  }

  test("checked Java uses the same source and execution count API") {
    // Written after main (unlike javaMain's members), so the site order checks that the methods move before it.
    val result = java("class Drawing { public static void main(String[] args) { draw(10); draw(20); Turtle.forward(10); } " +
      "static void draw(double n) { Turtle.forward(n); } static void unused() { Turtle.forward(99); } }").toBeExpression.startupTurtleRun
    assertEquals(result.completedCommands, List(forward(10), forward(20), forward(10)))
    assertEquals(result.nrOfCommandExecuted(forward(10)), 2)
    // The class's static methods are global functions, which precede the entry function main.
    assertEquals(result.turtleCommandSitesInCodeOrder.map(_.literalCommand), List(None, Some(forward(99)), Some(forward(10))))
    assertEquals(result.nrOfCommandInCodeIgnoreParameter(forward(0)), 3)
    assertEquals(result.nrOfLiteralCommandInCode(forward(10)), 1)
    assertEquals(result.nrOfUnresolvedCommandSitesInCode(forward(0)), 1)
    assertEquals(result.nrOfLiteralCommandInCode(forward(99)), 1)
  }

  test("checked Java signed and widened literals remain exact source matches") {
    val result = javaMain("Turtle.forward(-10); Turtle.forward(+20); Turtle.forward((30));").toBeExpression.startupTurtleRun
    List(-10.0, 20.0, 30.0).foreach { distance =>
      assertEquals(result.nrOfLiteralCommandInCode(forward(distance)), 1)
      assertEquals(result.nrOfCommandExecuted(forward(distance)), 1)
    }
  }

  test("checked Java preserves limit, cancellation and failure statuses with its source sites") {
    val infinite = javaMain("while(true) { Turtle.forward(1); }").toBeExpression
    val limited = staticTurtleRun(infinite.expression, ExecutionLimits(maxSteps = 20))
    assertEquals(limited.executionStatus, ExecutionOutcome.LimitExceeded)
    assertEquals(limited.turtleCommandSitesInCodeOrder.size, 1)
    intercept[IllegalArgumentException](limited.completedCommands)
    val cancelled = staticTurtleRun(infinite.expression, isCancelled = () => true)
    assertEquals(cancelled.executionStatus, ExecutionOutcome.Cancelled)
    val failed = javaMain("Turtle.forward(1); int bad = 4 / 0;").toBeExpression.startupTurtleRun
    assert(failed.executionStatus.isInstanceOf[ExecutionOutcome.Failed])
    assertEquals(failed.executedTurtleCommandsInOrder, List(forward(1)))
  }

  test("invalid execution limits are rejected at construction") {
    intercept[IllegalArgumentException](ExecutionLimits(maxSteps = 0))
    intercept[IllegalArgumentException](ExecutionLimits(maxCommands = -1))
    intercept[IllegalArgumentException](ExecutionLimits(maxCallDepth = 0))
    intercept[IllegalArgumentException](ExecutionLimits(maxLoopIterations = 0))
  }
}
