package it.evadid.workbook.review

import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader.DrawingTest
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGraphic
import it.evadid.workbook.interactions.programming.state.snap.SnapTurtleCatalog

/** Checks a review scheme adds to programming tasks ([[ReviewRegrade.checks]]), which learners never meet: unit tests
  * on the program's methods by their Python names, run on the shared program, so Java, Python and Snap answers alike.
  * Unit tests are single assertions, so each check is one.
  */
object ReviewChecks {
  private def check(id: String, test: String, drawing: Option[DrawingTest] = None): ProgrammingUnitTestGrader =
    ProgrammingUnitTestGrader("review-" + id, test, sharedProgram = true, drawingTest = drawing)

  private def command(pythonName: String): String = "\"" + SnapTurtleCatalog.turtleCommandByPythonName(pythonName) + "\""

  private def literal(value: Double): String = if value.isWhole then value.toLong.toString else value.toString

  /** `method(arguments)` moves the turtle only with the pen up. The pen state before a move is the last pen command
    * before it; the pen starts down.
    */
  def drawsNothing(id: String, method: String, arguments: Seq[Double]): ProgrammingUnitTestGrader = {
    val moves = Seq("forward", "backward", "goto_x_y", "set_x", "set_y", "home", "circle").map(command).mkString(", ")
    val (up, down) = (command("up"), command("down"))
    check(id,
      s"""assert all(command[0] not in ($moves)
         |           or [pen[0] for pen in commands[:index] if pen[0] in ($up, $down)][-1:] == [$up]
         |           for commands in [run_function("$method", [${arguments.map(literal).mkString(", ")}])["commands"]]
         |           for index, command in enumerate(commands))""".stripMargin)
  }

  /** `method(size)` draws `shape`, and with its recursive calls cut out it does not ([[DrawingTest.Matches]]). */
  def drawsRecursively(id: String, method: String, size: Int, shape: List[TurtleCommand[Double]]): ProgrammingUnitTestGrader =
    check(id, s"""assert run_function("$method", [$size])["status"] == "Completed"""",
      Some(DrawingTest.Matches(TurtleGraphic(shape), requireRecursion = true)))

  /** The program's start calls exactly `calls`, methods with their arguments, in this order. The start itself is not
    * traced, so its calls are those without a parent.
    */
  def startCalls(id: String, calls: Seq[(String, Seq[Double])]): ProgrammingUnitTestGrader = {
    val expected = calls.map((method, arguments) => s"(\"$method\", (${arguments.map(literal).map(_ + ",").mkString(" ")}))")
    check(id,
      s"""assert [(call["name"], call["arguments"]) for call in run_program(trace_calls=True)["calls"] if call["parent"] is None] == \\
         |    [${expected.mkString(", ")}]""".stripMargin)
  }
}
