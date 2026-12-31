package it.evadid.vm.modules

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleOperations}
import it.evadid.vm.execution.ExecutionOutcome
import it.evadid.vm.state.ProgrammingState
import munit.FunSuite

class BeModulesSpec extends FunSuite {
  private val mixed = ProgrammingState.fromRaw("forward(10)\nprint(1)\nright(90)\n", Python, KnownDependencies.libraries).toBeExpression

  test("the registry lists the predefined modules, each owning exactly its library's functions") {
    assertEquals(BeModules.all.map(_.name), Seq("Turtle", "SystemFunctionality", "Arduino", "Robot"))
    BeModules.all.foreach { module =>
      assert(module.library.methods.nonEmpty, module.name)
      assert(module.library.methods.forall(module.owns), module.name)
      assert(module.library.methods.forall(method => BeModules.of(method).contains(module)), module.name)
      assertEquals(BeModules.all.count(other => module.library.methods.exists(other.owns)), 1, module.name)
    }
    assertEquals(BeModules.Turtle.library, TurtleOperations.turtleClass)
    assert(BeModules.Turtle.dependency.nonEmpty)
  }

  test("the turtle keeps its own spellings") {
    assertEquals(BeModules.qualifiedName(TurtleOperations.turtleClass.methods.head), None)
    assertEquals(BeModules.of(TurtleOperations.turtleClass.methods.head), Some(BeModules.Turtle))
  }

  test("an expression lists the calls of one module's functions in source order") {
    assertEquals(mixed.expression.moduleCalls(BeModules.Turtle).map(_.funcDef.universalName),
      Vector("forward", "right"))
    val java = ProgrammingState.fromRaw("public class Main {\n  static void f() { Turtle.forward(5); }\n  public static void main(String[] args) { f(); }\n}", Java, KnownDependencies.libraries)
    assertEquals(java.toBeExpression.expression.moduleCalls(BeModules.Turtle).size, 1, "calls inside functions count too")
  }

  test("a run yields each module's executed calls as that module's typed commands, keeping their order") {
    val run = mixed.startupRun
    assertEquals(run.status, ExecutionOutcome.Completed)
    assertEquals(run.moduleCommands(BeModules.Turtle).map(_.name.universalInterpretation()), List("forward", "right"))
    assertEquals(run.recorded, List(ModuleCommand.Turtle(TurtleCommand.Forward(10.0)), ModuleCommand.System(SystemCommand.PrintToOut("1\n")),
      ModuleCommand.Turtle(TurtleCommand.Right(90.0))))
  }

  test("completed module commands refuse partial runs") {
    val failing = ProgrammingState.fromRaw("forward(10)\nvalues = [1]\nprint(values[5])\n", Python, KnownDependencies.libraries).toBeExpression.startupRun
    assertEquals(failing.moduleCommands(BeModules.Turtle).size, 1, "commands before the failure are kept")
    intercept[IllegalArgumentException](failing.completedModuleCommands(BeModules.Turtle))
  }
}
