package it.evadid.workbook.content

import it.evadid.workbook.abstractions.ElementId

import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.workbook.interactions.programming.findLine.FindLineProgrammingExercise
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget
import it.evadid.workbook.interactions.programming.{ProgrammingEditorConfig, ProgrammingExercise, ProgrammingGraders}
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}

/** The programs both embroidery workbooks explore, without stitches (they come in the chapter on stitching), and the
  * two exercises made of them (docs/lookandfeel/workbooks/embroidery.md): a program to explore is a find-line
  * exercise; a change to it is a recreation task that starts from the program and whose target is the drawing of the
  * changed program. The TurtleStitch projects they come from stay in `existingProjects/` for the stitching chapter.
  */
object EmbroideryExplorations {
  /** One line straight ahead. */
  val forwardOnly: String = "turtle.forward(100)\n"

  /** A line, back to the start without drawing, and a shorter diagonal from there. */
  def penUpAndDown(x: Int = 0, y: Int = 0): String =
    s"turtle.goto(0, 0)\nturtle.forward(100)\nturtle.penup()\nturtle.goto($x, $y)\nturtle.pendown()\nturtle.right(45)\nturtle.forward(50)\n"

  /** Two sides of a triangle; with three repetitions the triangle. */
  def repeatedTurn(times: Int = 2): String = s"for _ in range($times):\n    turtle.forward(100)\n    turtle.right(120)\n"

  /** Squares side by side: `squares` times a shape of `corners` sides of 50, then 100 further without drawing. */
  def shapesInARow(squares: Int = 2, corners: Int = 4, turn: Int = 90): String =
    s"for _ in range($squares):\n    turtle.setheading(0)\n    for _ in range($corners):\n        turtle.forward(50)\n        turtle.right($turn)\n" +
      "    turtle.penup()\n    turtle.setheading(0)\n    turtle.forward(100)\n    turtle.pendown()\n"

  /** Ten squares growing by 25, each 150 to the right of the previous; as given its block ignores the length and turns
    * 80 degrees, the error to find and fix.
    */
  def countedSquares(fixed: Boolean): String = {
    val (side, turn) = if fixed then ("laenge", 90) else ("100", 80)
    s"def quadrat(laenge: int) -> None:\n    for _ in range(4):\n        turtle.forward($side)\n        turtle.right($turn)\n\n" +
      "def main() -> None:\n    for i in range(1, 11):\n        turtle.pendown()\n        quadrat(i * 25)\n        turtle.penup()\n" +
      "        turtle.setheading(0)\n        turtle.forward(150)\n\n\nmain()\n"
  }

  /** The rules of the tasks: turtle commands with blocks, loops, variables and operators. */
  val editorConfig: ProgrammingEditorConfig = ProgrammingEditorConfig(
    allowedDependencies = Seq(KnownDependencies.turtle, KnownDependencies.system))

  /** The Python program of the statements `code`, whose turtle commands name their module (`turtle.forward(100)`), taken as
    * it is: nothing is read while the workbook is built.
    */
  def program(code: String): ProgrammingState =
    ProgrammingStateTextBased.single(Python, ("import turtle\n\n" + code).trim, Set(KnownDependencies.turtle))

  /** `code` to explore: which statement draws its line `lineIndex`. */
  def explore(id: String, code: String, lineIndex: Int): FindLineProgrammingExercise =
    FindLineProgrammingExercise(ElementId(id), program(code), lineIndex)

  /** Changing `code` until it draws what `changed` does; `task` is what the editor shows as the task. */
  def change(id: String, code: String, changed: String, task: LanguageMapContentId): ProgrammingExercise =
    ProgrammingExercise.recreateTurtleShape(ElementId(id), program(code), ShapeTarget.SampleSolution(program(changed)),
      editorConfig = editorConfig, graders = ProgrammingGraders(), instructionText = Some(task))
}
