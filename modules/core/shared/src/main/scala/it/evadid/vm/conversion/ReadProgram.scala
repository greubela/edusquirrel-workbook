package it.evadid.vm.conversion

import it.evadid.vm.diagnostics.CodeLocation
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineFunction, BeDependency}
import it.evadid.vm.conversion.layer.AppliedPattern
import it.evadid.vm.conversion.layer.SourceIdentity
import it.evadid.vm.state.ProgrammingStateBeExpression

/** A program read to the shared tree ([[ProgrammingStateConverter.read]]), with what reading recorded about its
  * source: the patterns it applied, where the bound parts come from and which function each source function became
  * (spans of the module text they were read from), and the libraries it calls.
  *
  * @param calledLibraries the known libraries whose functions the program calls: those it depends on, and those it calls
  *                        without depending on them, whose calls are part of its unknown dependency. Reading never adds
  *                        them to the program; an editor or exercise may ([[ProgrammingStateConverter.calledLibraries]]).
  */
final case class ReadProgram(program: ProgrammingStateBeExpression, appliedPatterns: Vector[AppliedPattern],
    sourceOrigins: Map[SourceIdentity[BeExpression], CodeLocation], sourceFunctions: Map[CodeLocation, BeDefineFunction],
    calledLibraries: Set[BeDependency] = Set.empty)
