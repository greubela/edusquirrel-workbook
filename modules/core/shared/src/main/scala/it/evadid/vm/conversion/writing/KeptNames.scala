package it.evadid.vm.conversion.writing

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.naming.SourceNames

/** The names a program's source kept as written uses ([[BeSourcePlaceholder]]). A writer spells the program's variables,
  * functions and members of these names as they are there instead of in its language's style, as the kept source would
  * miss them otherwise.
  */
private[conversion] object KeptNames {
  def of(program: BeExpression): Set[String] = program.subtree.collect { case source: BeSourcePlaceholder => SourceNames.namesIn(source.originalSource) }
    .flatten.flatMap(name => Seq(name, name.dropWhile(_ == '_'))).toSet
}
