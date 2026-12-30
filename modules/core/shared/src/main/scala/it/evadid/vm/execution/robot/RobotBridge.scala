package it.evadid.vm.execution.robot

import it.evadid.core.util.io.JsonText
import it.evadid.vm.modules.RobotFunctionality
import it.evadid.vm.modules.RobotFunctionality.Kind

import scala.util.Try

/** How a program running in Pyodide reaches the world's rules ([[RobotWorld]]): the worker registers [[function]] as the
  * Python module [[module]], and the robot's stubs of execution Python
  * ([[it.evadid.vm.conversion.ExecutionRecording.robot]]) call it with the world's JSON text and the operation's canonical
  * name. It holds no state: Python keeps the world and passes it with each call.
  */
object RobotBridge {
  /** The Python module the worker registers. */
  val module = "_eva_robot"

  /** The module's function, `apply(world, operation)`. */
  val function = "apply"

  /** The answer to `operation` (a canonical name) in `world` (Robot Karol's JSON world), as JSON text: the world after an
    * action, `{"world": text}`; a query's answer with the unchanged world, `{"world": text, "answered": true}`; or why
    * the operation cannot run, `{"error": reason}`.
    */
  def apply(world: String, operation: String): String = {
    val answer = for {
      current <- Try(JsonText.read[RobotWorld](world)).toOption.toRight(s"Unreadable robot world")
      found <- RobotFunctionality.canonical(operation).toRight(s"Unknown robot operation $operation")
      result <- found.kind match {
        case Kind.Does(action) => current.apply(action).map(next => ujson.Obj("world" -> JsonText.write(next)))
        case Kind.Asks(query) => Right(ujson.Obj("world" -> world, "answered" -> current.answer(query)))
      }
    } yield result
    JsonText.render(answer.fold(reason => ujson.Obj("error" -> reason), identity))
  }
}
