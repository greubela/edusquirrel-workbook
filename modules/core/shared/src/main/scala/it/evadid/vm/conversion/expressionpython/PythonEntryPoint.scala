package it.evadid.vm.conversion.expressionpython

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.printing.{EntryFunction, ModuleLayout}
import it.evadid.vm.naming.BeEntityName

/** Python's entry point: the program's main sequence is printed as `def main():` followed by `main()`.
  *
  * A program with an entry function ([[it.evadid.vm.conversion.printing.EntryFunction]]) prints as it is. Other
  * startup code, such as a Python script's, is wrapped: [[ModuleLayout]] decides what stays at module level, and the
  * module variables the wrapped statements assign are declared `global`, so they stay the program's variables.
  */
object PythonEntryPoint {
  private val mainName = BeEntityName.fromCodeString("main")
  /** The program as `def main():`, called at the end of the module, laid out as Java's `Main` is ([[ModuleLayout]]): the
    * entry function's body runs after startup's other statements, whose module variables `main` declares `global`.
    * A program that defines a function or class named `main` that is no entry function (names are compared by their
    * parts, so a class `Main` counts) keeps its startup at module level, so the entry point cannot replace or shadow it.
    * Classes started by one class's static `main` ([[EntryFunction.entryClass]]) print as they are: `Main.main()`.
    */
  def wrap(program: BeStartProgram): BeStartProgram = {
    val (rest, entryBody) = EntryFunction.split(program)
    if EntryFunction.entryClass(program).nonEmpty then program
    else if rest.startSequence.exists(_.body.exists {
      case definition: BeDefineFunction => definition.functionTypeInfo.displayName.universalInterpretation() == mainName.universalInterpretation()
      case definition: BeDefineClass => definition.name.universalInterpretation() == mainName.universalInterpretation()
      case _ => false
    }) then program
    else wrapped(rest, entryBody)
  }

  private def wrapped(program: BeStartProgram, entryBody: Seq[BeExpression]): BeStartProgram = {
    val layout = ModuleLayout.of(program)
    // The Python printer declares the module variables that `main` assigns `global`.
    val entry = BeDefineFunction(Nil, None, BeSequence.optionalBody((layout.main ++ entryBody).toList),
      BeDefineFunction.functionInfo(mainName))
    BeStartProgram(Some(BeSequence.optionalBody((layout.module :+ entry :+ BeFunctionCall.fromDefinition(entry, Map.empty)).toList)))
  }
}
