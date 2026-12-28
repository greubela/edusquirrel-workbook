package it.evadid.vm.conversion.binding

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.printing.EntryFunction

/** Python's part of binding ([[ParsedProgramBuilder.arranged]]): the neutral program of
  * [[it.evadid.vm.conversion.pythoncode.PythonToNeutral]] bound as the shared tree holds it. A `def main(): …` entry
  * point called at the end is the main sequence, see [[it.evadid.vm.conversion.pythoncode.BeToPython.entryPoint]].
  */
private[conversion] object PythonToExpression {
  /** The bound top-level `statements` of a Python part without an empty entry function and its call
    * ([[EntryFunction.withoutEmpty]]), so an empty program stays empty.
    */
  def arranged(statements: List[BeExpression]): List[BeExpression] =
    EntryFunction.withoutEmpty(BeStartProgram(BeSequence.optionalBody(statements))).startSequence.fold(List.empty[BeExpression])(_.body.toList)
}
