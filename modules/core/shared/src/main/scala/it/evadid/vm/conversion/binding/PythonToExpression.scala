package it.evadid.vm.conversion.binding

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeDependency}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.binding.{ParsedProgramBuilder, SymbolTable}
import it.evadid.vm.conversion.printing.EntryFunction
import it.evadid.vm.conversion.layer.{SourceIdentity, SourceSpan}
import it.evadid.vm.conversion.neutral.NeutralProgram

/** Python's binding: the neutral program ([[it.evadid.vm.conversion.pythoncode.PythonToNeutral]]) → shared expression
  * tree. A `def main(): …` entry point called at the end is the main sequence, see [[it.evadid.vm.conversion.pythoncode.BeToPython.entryPoint]].
  */
private[conversion] object PythonToExpression {
  /** The definitions the builder bound, for analyses that need them. */
  final case class Details(definedClasses: List[BeDefineClass], definedFunctions: List[BeDefineFunction],
      definedVariables: List[BeDefineVariable], currentlyKnownStructures: SymbolTable.CurrentlyKnownStructures, codeExpression: BeSequence,
      sourceFunctions: Map[SourceSpan, BeDefineFunction], sourceOrigins: Map[SourceIdentity[BeExpression], SourceSpan],
      missingLibraries: Set[BeDependency])

  /** Binding for Python ([[it.evadid.vm.conversion.Pipelines.rawToBe]]): the program of the neutral program, binding
    * library calls to the libraries of `dependencies`.
    */
  def convert(neutral: NeutralProgram, dependencies: Set[BeDependency]): (BeProgram, Details) = {
    val built = ParsedProgramBuilder(Python).build(neutral, dependencies)
    val start = EntryFunction.withoutEmpty(BeStartProgram(built.expression))
    val live = start.subtree.collect { case function: BeDefineFunction => SourceIdentity(function) }.toSet
    (BeProgram(start), Details(built.context.definedClasses, built.context.definedFunctions, built.context.definedVariables,
      built.context.structures, start.startSequence.getOrElse(built.expression),
      built.sourceFunctions.filter((_, definition) => live(SourceIdentity(definition))), built.sourceOrigins, built.missingLibraries))
  }
}
