package it.evadid.vm.conversion

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.layer.AppliedPattern
import it.evadid.vm.parsing.source.{SourceIdentity, SourceSpan}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression

/** A program read to the shared tree ([[ProgrammingStateConverter.read]]), with what reading recorded about its
  * source: the patterns it applied and where the bound parts come from (spans of the module text they were read from).
  */
final case class ReadProgram(program: ProgrammingStateBeExpression, appliedPatterns: Vector[AppliedPattern],
    sourceOrigins: Map[SourceIdentity[BeExpression], SourceSpan])
