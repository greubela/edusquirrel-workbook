package it.evadid.vm.conversion

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.conversion.layer.AppliedPattern
import it.evadid.vm.parsing.source.{SourceIdentity, SourceSpan}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression

/** A program read to the shared tree ([[ProgrammingStateConverter.read]]), with what reading recorded about its
  * source: the patterns it applied, where the bound parts come from and which function each source function became
  * (spans of the module text they were read from).
  */
final case class ReadProgram(program: ProgrammingStateBeExpression, appliedPatterns: Vector[AppliedPattern],
    sourceOrigins: Map[SourceIdentity[BeExpression], SourceSpan], sourceFunctions: Map[SourceSpan, BeDefineFunction])
