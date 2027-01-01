package it.evadid.vm.execution.python

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtlePathBuilder}
import it.evadid.vm.execution.unittest.CPythonRuntime
import it.evadid.vm.execution.{ExecutionLimits, ExecutionOutcome, ProgramLogEntry, ProgramRunRequest}
import it.evadid.vm.modules.{ModuleCommand, SystemCommand}
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.worker.WorkerCommands.RunProgramRequest
import it.evadid.workbook.content.ShapeOfTheDay
import it.evadid.workbook.elements.structure.ExerciseSelection
import munit.FunSuite

/** A program that asks where the turtle is, as Python runs it: its stubs keep the position by rules of their own
  * ([[it.evadid.vm.conversion.ExecutionRecording]]), which must be those of [[TurtlePathBuilder]].
  */
class TurtleQueriesInPythonSpec extends FunSuite {
  /** What `program` prints, and its turtle's commands. */
  private def run(program: String, limits: ExecutionLimits = ExecutionLimits()): (Seq[String], Seq[TurtleCommand[Double]]) = {
    assume(CPythonRuntime.available)
    val state = ProgrammingState.fromRaw(program, Python, Set(KnownDependencies.turtle))
    val ran = CPythonRuntime.run(RunProgramRequest(state, ProgramRunRequest(limits = limits)).python.toOption.get)
    assertEquals(PythonConsoleProgram.outcome(ran.value), ExecutionOutcome.Completed)
    val entries = ran.log.map(_.entry)
    (entries.collect { case ProgramLogEntry.Module(ModuleCommand.System(SystemCommand.PrintToOut(text)), _) => text }.mkString.linesIterator.toSeq,
      entries.collect { case ProgramLogEntry.Module(ModuleCommand.Turtle(command), _) => command })
  }

  /** Runs `programs` one after the other, each from the start with names of its own, and compares where Python and [[TurtlePathBuilder]] see
    * the turtle after each; a last step forward makes its heading count.
    */
  private def assertAlike(programs: Seq[(String, String)]): Unit = {
    val asking = "import turtle\n" + programs.map((_, program) =>
      s"turtle.reset()\nexec(${ujson.Str(s"$program\nforward(100)\nprint(xcor(), ycor())\n").render()}, dict(vars(turtle)))\n").mkString
    val (printed, commands) = run(asking, ExecutionLimits(maxSteps = Int.MaxValue, maxCommands = Int.MaxValue, maxCalls = Int.MaxValue))
    val drawings = commands.foldLeft(Vector.empty[Vector[TurtleCommand[Double]]]) {
      case (drawings, TurtleCommand.Reset) => drawings :+ Vector.empty
      case (drawings, command) => drawings.init :+ (drawings.last :+ command)
    }
    assertEquals(drawings.size, programs.size)
    assertEquals(printed.size, programs.size)
    programs.zip(printed).zip(drawings).foreach { case (((name, _), position), drawing) =>
      val turtle = TurtlePathBuilder[Double]().movedBy(drawing)
      position.split(' ').map(_.toDouble).zip(Seq(turtle.getX(), turtle.getY())).foreach(assertEqualsDouble(_, _, 1e-6, name))
    }
  }

  test("a query answers the turtle's position and is not logged") {
    val (printed, commands) = run("points = []\nforward(30)\nleft(90)\npoints.append((xcor(), get_y()))\nforward(round(xcor()))\nprint(points, round(ycor()))\n")
    assertEquals(printed, Seq("[(30.0, 0.0)] 30"))
    assertEquals(commands, Seq(TurtleCommand.Forward(30.0), TurtleCommand.Left(90.0), TurtleCommand.Forward(30.0)))
  }

  test("every command leaves the turtle where the interpreter's turtle is") {
    val turned = "goto(12, -7)\nsetheading(200)\n"
    assertAlike(Seq("forward(30)", "bk(30)", "left(50)", "rt(50)", "goto(3, 4)", "setx(-5)", "sety(8)", "home()", "setheading(-30)",
      "circle(40)", "circle(-40)", "circle(40, 120)", "circle(40, -120)", "circle(-40, 120, 5)", "circle(0)", "arc_left(40, 90)", "arc_right(40, 90)",
      "penup()", "clear()", "forward()", "goto(1)", "forward('a')").map(call => call -> (turned + call)))
  }

  test("every shape of the day ends where the interpreter's turtle does") {
    val solutions = ShapeOfTheDay.createWorkbook.sections.flatMap(_.sectionContent).collect { case selection: ExerciseSelection => selection.choices }.flatten
      .flatMap(choice => choice.exercise.graders.sampleSolution.map(choice.exercise.elementId.text -> _.toPythonCode))
    assertEquals(solutions.size, ShapeOfTheDay.schedule.size)
    assertAlike(solutions)
  }
}
