package it.evadid.vm.conversion.binding

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.code.defining.{BeDefineFunction, BeDependency}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.printing.EntryFunction
import it.evadid.vm.conversion.layer.SourceIdentity
import it.evadid.vm.conversion.neutral.NeutralProgram

/** Python's binding: the neutral program ([[it.evadid.vm.conversion.pythoncode.PythonToNeutral]]) → shared expression
  * tree. A `def main(): …` entry point called at the end is the main sequence, see [[it.evadid.vm.conversion.pythoncode.BeToPython.entryPoint]].
  */
private[conversion] object PythonToExpression {
  /** Binding for Python ([[it.evadid.vm.conversion.Pipelines.rawToBe]]): the program of the neutral program, binding
    * library calls to the libraries of `dependencies`; an empty entry function is left out, and with it its source.
    */
  def convert(neutral: NeutralProgram, dependencies: Set[BeDependency]): ParsedProgramBuilder.Bound = {
    val built = ParsedProgramBuilder(Python).build(neutral, dependencies)
    val start = EntryFunction.withoutEmpty(BeStartProgram(built.expression))
    val live = start.subtree.collect { case function: BeDefineFunction => SourceIdentity(function) }.toSet
    ParsedProgramBuilder.Bound(start, built.sourceOrigins, built.sourceFunctions.filter((_, definition) => live(SourceIdentity(definition))),
      built.missingLibraries)
  }
}
