package it.evadid.vm.execution.turtle

import it.evadid.vm.modules.ModuleCommand
import it.evadid.core.util.io.JsonText
import munit.FunSuite
import upickle.default.writeJs

/** The register's records are consistent: every spelling names one operation, and every drawing command reads back
  * from its recorded form and carries its operation's persisted name as its `$type` tag.
  */
class TurtleOperationsSpec extends FunSuite {
  private val operations = TurtleOperations.operations

  test("every spelling and Snap selector names exactly one operation") {
    val spellings = operations.flatMap(operation => (operation.name +: (operation.aliases ++ operation.pythonName)).distinct)
    assertEquals(spellings.diff(spellings.distinct), Nil)
    spellings.foreach(spelling => assert(TurtleOperations.named(spelling).nonEmpty, spelling))
    val selectors = operations.flatMap(_.snap.map(_.selector))
    assertEquals(selectors.diff(selectors.distinct), Nil)
    operations.foreach(operation => operation.snap.foreach(block => assertEquals(TurtleOperations.named(block.name), Some(operation))))
  }

  test("each drawing command is the call of its operation, is recorded in its form and tagged with its persisted name") {
    val sample = 3.0
    operations.foreach { operation =>
      val calls = (0 to 3).flatMap(count => operation.decode(Seq.fill(count)(sample), Nil)) ++ operation.decode[Double](Nil, Seq("red"))
      assertEquals(calls.isEmpty, operation.query.nonEmpty, operation.name)
      calls.foreach { command =>
        assertEquals(TurtleOperations.of(command), Some(operation), command)
        assertEquals(command.name, TurtleOperations.name(operation), command)
        val recorded = ModuleCommand.Turtle(command)
        assertEquals(JsonText.read[ModuleCommand](JsonText.write(recorded)), recorded, command)
        operation.command match {
          case TurtleOperation.Command.Drawing(persisted, _, _, _) =>
            val tag = writeJs[TurtleCommand[Double]](command) match {
              case ujson.Str(name) => name
              case value => value("$type").str
            }
            assertEquals(tag, persisted, command)
          case _ =>
        }
      }
    }
  }
}
