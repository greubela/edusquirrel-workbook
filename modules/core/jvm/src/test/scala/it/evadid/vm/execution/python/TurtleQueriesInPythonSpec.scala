package it.evadid.vm.execution.python

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtlePathBuilder}
import it.evadid.vm.execution.unittest.CPythonRuntime
import it.evadid.vm.execution.{BeProgramInterpreter, ExecutionLimits, ExecutionOutcome, ProgramLogEntry, ProgramRunRequest}
import it.evadid.vm.modules.{ModuleCommand, SystemCommand}
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.worker.WorkerCommands.RunProgramRequest
import it.evadid.workbook.content.ShapeOfTheDay
import it.evadid.workbook.elements.structure.ExerciseSelection
import munit.FunSuite

import scala.concurrent.duration.Duration

/** A program that asks where the turtle is, as Python runs it: its stubs keep the position by rules of their own
  * ([[it.evadid.vm.conversion.ExecutionRecording]]), which must be those of [[TurtlePathBuilder]].
  */
class TurtleQueriesInPythonSpec extends FunSuite {
  // All shapes of the year run in one test, which a busy machine takes long for.
  override val munitTimeout: Duration = Duration(2, "min")

  private def ran(program: String, limits: ExecutionLimits = ExecutionLimits()) = {
    assume(CPythonRuntime.available)
    val state = ProgrammingState.fromRaw(program, Python, Set(KnownDependencies.turtle))
    CPythonRuntime.run(RunProgramRequest(state, ProgramRunRequest(limits = limits)).python.toOption.get)
  }

  /** What `program` prints, and its turtle's commands. */
  private def run(program: String, limits: ExecutionLimits = ExecutionLimits()): (Seq[String], Seq[TurtleCommand[Double]]) = {
    val result = ran(program, limits)
    assertEquals(PythonConsoleProgram.outcome(result.value), ExecutionOutcome.Completed)
    val entries = result.log.map(_.entry)
    (entries.collect { case ProgramLogEntry.Module(ModuleCommand.System(SystemCommand.PrintToOut(text)), _) => text }.mkString.linesIterator.toSeq,
      entries.collect { case ProgramLogEntry.Module(ModuleCommand.Turtle(command), _) => command })
  }

  /** Runs `programs` one after the other, each from the start with names of its own, and compares where Python and
    * [[TurtlePathBuilder]] see the turtle after each and a step further, which its heading leads to. Programs ask for a
    * sign or for 0 (`xcor() < 0`), so these must be the same.
    */
  private def assertAlike(programs: Seq[(String, String)]): Unit = {
    val asking = "import turtle\n" + programs.map((_, program) => s"import turtle\nturtle.reset()\nexec(" +
      ujson.Str(s"from turtle import *\n$program\nprint(xcor(), ycor(), end=' ')\nforward(100)\nprint(xcor(), ycor())\n").render() + ", dict(vars(turtle)))\n").mkString
    val (printed, commands) = run(asking, ExecutionLimits(maxSteps = Int.MaxValue, maxCommands = Int.MaxValue, maxCalls = Int.MaxValue))
    val drawings = commands.foldLeft(Vector.empty[Vector[TurtleCommand[Double]]]) {
      case (drawings, TurtleCommand.Reset) => drawings :+ Vector.empty
      case (drawings, command) => drawings.init :+ (drawings.last :+ command)
    }
    assertEquals(drawings.size, programs.size)
    assertEquals(printed.size, programs.size)
    programs.zip(printed).zip(drawings).foreach { case (((name, _), positions), drawing) =>
      val turtle = TurtlePathBuilder[Double]().movedBy(drawing.init)
      val further = turtle.movedBy(drawing.takeRight(1))
      val expected = Seq(turtle.getX(), turtle.getY(), further.getX(), further.getY())
      val answered = positions.split(' ').map(_.toDouble).toSeq
      answered.zip(expected).foreach(assertEqualsDouble(_, _, 1e-6, name))
      assertEquals(answered.map(math.signum), expected.map(math.signum), s"$name: $answered, $expected")
    }
  }

  test("a query answers the turtle's position and is not logged") {
    val (printed, commands) = run("from turtle import *\npoints = []\nforward(30)\nleft(90)\npoints.append((xcor(), ycor()))\nforward(round(xcor()))\nprint(points, round(ycor()))\n")
    assertEquals(printed, Seq("[(30.0, 0.0)] 30"))
    assertEquals(commands, Seq(TurtleCommand.Forward(30.0), TurtleCommand.Left(90.0), TurtleCommand.Forward(30.0)))
  }

  test("every command leaves the turtle where the interpreter's turtle is") {
    val turned = "from turtle import *\ngoto(12, -7)\nsetheading(200)\n"
    assertAlike(Seq("forward(30)", "bk(30)", "left(50)", "rt(50)", "goto(3, 4)", "setx(-5)", "sety(8)", "home()", "setheading(-30)",
      "circle(40)", "circle(-40)", "circle(40, 120)", "circle(40, -120)", "circle(-40, 120, 5)", "circle(0)", "arc_left(40, 90)", "arc_right(40, 90)",
      "from turtle import *\nhome()\nfor _ in range(4):\n    forward(100)\n    left(90)", "goto(1e-14, -1e-14)", "penup()", "clear()", "forward()", "goto(1)", "forward('a')").map(call => call -> (turned + call)))
  }

  test("a circle of a number of steps that is none fails as the interpreter's does") {
    Seq("0.5", "0", "-3", "2.5", "1e12").foreach { steps =>
      val program = s"from turtle import *\ncircle(40, 360, $steps)\n"
      assertEquals(BeProgramInterpreter.run(ProgrammingState.fromRaw(program, Python, Set(KnownDependencies.turtle)).toBeExpression.expression).status, ExecutionOutcome.Failed(TurtlePathBuilder.invalidSteps), steps)
      val error = PythonConsoleProgram.outcome(ran(program).value) match {
        case ExecutionOutcome.Failed(message) => message
        case other => fail(s"$steps: $other")
      }
      assert(error.contains(TurtlePathBuilder.invalidSteps), error)
    }
  }

  test("every shape of the day ends where the interpreter's turtle does") {
    val solutions = ShapeOfTheDay.createWorkbook.sections.flatMap(_.sectionContent).collect { case selection: ExerciseSelection => selection.choices }.flatten
      .flatMap(choice => choice.exercise.graders.sampleSolution.map(choice.exercise.elementId.text -> _.toPythonCode))
    assertEquals(solutions.size, ShapeOfTheDay.schedule.size)
    assertAlike(solutions)
  }

  test("a program that ends as one for Python's own turtle runs") {
    assertEquals(run("from turtle import *\nforward(10)\nprint(xcor())\nmainloop()\ndone()\n"), (Seq("10.0"), Seq(TurtleCommand.Forward(10.0))))
  }
}
