package it.evadid.vm.execution.turtle

import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.util.io.JsonText
import it.evadid.vm.execution.python.PythonModuleStubs
import it.evadid.vm.modules.ModuleCommand

/** How a program running in Pyodide learns where its turtle is, by the interpreter's rules ([[TurtlePathBuilder]]): the
  * worker registers [[function]] as the Python module [[module]], and the turtle's stubs of execution Python
  * ([[it.evadid.vm.conversion.ExecutionRecording]]) call it for a query ([[TurtleQuery]]). It holds no state: Python keeps
  * where the turtle was at the last query and the calls since.
  */
object TurtleBridge {
  /** The Python module the worker registers. */
  val module = "_eva_turtle_bridge"

  /** The module's function, `answer(turtle, calls, query)`. */
  val function = "answer"

  /** Where the turtle starts, as [[apply]] takes and returns it: its x, its y (pointing up) and its heading in degrees. */
  val start: String = JsonText.write(Seq(0.0, 0.0, 0.0))

  /** The answer to `query` (a [[TurtleQuery]]'s name) after `calls`, a JSON array of recorded calls
    * ([[PythonModuleStubs.Recorded]]), from `turtle` on, as JSON text: `{"turtle": text, "answered": number}`.
    */
  def apply(turtle: String, calls: String, query: String): String = {
    val from = JsonText.read[(Double, Double, Double)](turtle)
    val commands = JsonText.read[Seq[PythonModuleStubs.Recorded]](calls).map(_.command).collect { case ModuleCommand.Turtle(command) => command }
    val after = TurtlePathBuilder[Double]().penUp().goto(from._1, from._2).setHeading(from._3).movedBy(commands)
    JsonText.render(ujson.Obj("turtle" -> JsonText.write(Seq(after.getX(), after.getY(), after.heading())),
      "answered" -> after.answer(TurtleQuery.valueOf(query))))
  }
}
