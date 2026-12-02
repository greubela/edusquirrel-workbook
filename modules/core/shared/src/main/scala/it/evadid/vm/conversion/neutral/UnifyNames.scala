package it.evadid.vm.conversion.neutral

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.layer.PipelineMessage
import it.evadid.vm.conversion.neutral.{NeutralProgram, NeutralTree}
import it.evadid.vm.conversion.layer.{ReplacementPattern, SameTypePattern}

/** Module 6: every spelling of a name of the exercise's name dictionary ([[ProgrammingEnvironment.names]]) becomes one
  * spelling, so `zeichneQuadrat()` calls a function defined as `drawSquare`. The binder then gives that spelling its
  * dictionary entry ([[ProgrammingEnvironment.entityName]]), which printers write in the selected human language. Library,
  * intrinsic and built-in names are unified by [[it.evadid.vm.conversion.intrinsics.IntrinsicSpellings]] and the binder's
  * known names.
  */
final case class UnifyNames(environment: ProgrammingEnvironment) extends SameTypePattern[NeutralProgram] {
  override val id = "names-unify-dictionary-spellings"

  override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
    "Every spelling of a dictionary name means that name.", "Jede Schreibweise eines Namens aus dem Wörterbuch bedeutet diesen Namen.")

  override def matchesPattern(ast: NeutralProgram): Boolean = environment.names.nonEmpty && replaced(ast) != ast

  override protected def astWithReplacement(in: NeutralProgram): NeutralProgram = replaced(in)

  override val inverter: Option[ReplacementPattern[NeutralProgram, NeutralProgram]] = None

  private def replaced(program: NeutralProgram): NeutralProgram = NeutralTree.renamed(program)(environment.canonicalSpelling)
}
