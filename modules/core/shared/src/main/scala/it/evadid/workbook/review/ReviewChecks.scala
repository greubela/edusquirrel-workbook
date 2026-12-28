package it.evadid.workbook.review

import it.evadid.vm.execution.{ProgramEntry, ProgramValue}
import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader.pythonNumber

/** Checks a review scheme adds to programming tasks ([[ReviewRegrade.checks]]), which learners never meet: unit tests
  * on the program's methods by their Python names, run on the shared program, so Java, Python and Snap answers alike.
  * Unit tests are single assertions, so each check is one.
  */
object ReviewChecks {
  private def check(id: String, test: String): ProgrammingUnitTestGrader =
    ProgrammingUnitTestGrader("review-" + id, test, sharedProgram = true)

  private def command(pythonName: String): String = "\"" + TurtleOperations.named(pythonName).fold(pythonName)(_.python) + "\""

  /** `method(arguments)` moves the turtle only with the pen up. The pen state before a move is the last pen command
    * before it; the pen starts down.
    */
  def drawsNothing(id: String, method: String, arguments: Seq[Double]): ProgrammingUnitTestGrader = {
    val moves = Seq("forward", "backward", "goto_x_y", "set_x", "set_y", "home", "circle").map(command).mkString(", ")
    val (up, down) = (command("up"), command("down"))
    check(id,
      s"""assert all(command[0] not in ($moves)
         |           or [pen[0] for pen in commands[:index] if pen[0] in ($up, $down)][-1:] == [$up]
         |           for commands in [run_function("$method", [${arguments.map(pythonNumber).mkString(", ")}])["commands"]]
         |           for index, command in enumerate(commands))""".stripMargin)
  }

  /** `method(size)` calls itself down to `method(0)`, one size smaller each time: `size + 1` calls of `method`, the
    * first ones `method(size)`, `method(size - 1)`, `method(size - 2)` ([[ProgrammingUnitTestGrader.calls]]). What it
    * draws is the task's shape test's.
    */
  def recursesDown(id: String, method: String, size: Int): ProgrammingUnitTestGrader =
    ProgrammingUnitTestGrader.calls("review-" + id, ProgramEntry.call(method, ProgramValue.Integer(size)), method, size + 1,
      (size to (size - 2).max(0) by -1).map(n => Seq(n.toDouble)))

  /** The program's start calls exactly `calls`, methods with their arguments, in this order. The start itself is not
    * traced, so its calls are those without a parent.
    */
  def startCalls(id: String, calls: Seq[(String, Seq[Double])]): ProgrammingUnitTestGrader = {
    val expected = calls.map((method, arguments) => s"(\"$method\", (${arguments.map(pythonNumber).map(_ + ",").mkString(" ")}))")
    check(id,
      s"""assert [(call["name"], call["arguments"]) for call in run_program(trace_calls=True)["calls"] if call["parent"] is None] == \\
         |    [${expected.mkString(", ")}]""".stripMargin)
  }
}
