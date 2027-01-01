package it.evadid.vm.conversion

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable, BeFunctionSignature}
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.printing.{EntryFunction, ModuleLayout, StaticClassModule}
import it.evadid.vm.naming.BeEntityName

/** The Python a unit test runs against when it does not run Python as written
  * ([[it.evadid.vm.execution.RunnableProgram.testModule]]): written here, beside the writer steps it uses. Apart from
  * runnable Python ([[RunnableSource.module]]), as a test runs only a program without parts to raise, and calls the
  * program's functions by the names they have at module level.
  */
private[evadid] object UnitTestModule {
  /** `expression` printed as Python as it is, if it has no part without a shared form. */
  def printed(expression: BeExpression): Either[String, String] =
    translatable(expression).map(_ => WritingSteps.pythonForExecution(expression).orThrow)

  /** Why a test cannot run `expression`: a part without a shared form, which Python cannot run. */
  private def translatable(expression: BeExpression): Either[String, Unit] =
    Either.cond(!expression.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]), (),
      "The program contains code that cannot be translated for unit-test execution.")

  /** `expression` as the shared module: its functions at module level and its startup as a function of its own, so
    * that tests call functions by the names they have there. The module's source, its startup function's name and the
    * Python names of its functions.
    */
  def shared(expression: BeExpression): Either[String, (String, String, Set[String])] =
    translatable(expression).flatMap { _ =>
      // An entry class of static members only (Java's class Main) is the module whose functions tests call.
      val program = StaticClassModule.asModule(expression match {
        case start: BeStartProgram => start
        case sequence: BeSequence => BeStartProgram(sequence)
        case other => BeStartProgram(BeSequence.optionalBody(List(other)))
      })
      // Tests run the whole program as startup: the entry function is the program, not a function they call.
      val layout = ModuleLayout.of(EntryFunction.lowered(program))
      val functionNames = layout.module.collect {
        case definition: BeDefineFunction if !BeProgram.isUnusedCode(definition) => FunctionNames.defined(definition)
      }
      val functions = functionNames.toSet
      if functions.size != functionNames.size then Left("Two functions have the same name after conversion to Python.")
      else {
        val variables = layout.module.collect { case variable: BeDefineVariable => ModuleLayout.name(variable) } ++
          layout.module.flatMap(ModuleLayout.assigned).map(ModuleLayout.name)
        val occupied = functions ++ variables
        val startupBody = BeSequence.optionalBody(layout.main.toList)
        val startup = Iterator.from(0).map(index => BeEntityName.fromCodeString(s"workbook_test_startup_$index"))
          .map(name => BeFunctionSignature.function(name, Nil, None).defined(startupBody))
          .find(definition => !occupied(FunctionNames.defined(definition))).get
        val module = BeStartProgram(BeSequence.optionalBody((layout.module :+ startup).toList))
        Right((WritingSteps.pythonForExecution(module).orThrow, FunctionNames.defined(startup), functions))
      }
    }
}
