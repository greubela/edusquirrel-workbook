package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Java, ProgrammingLanguage, Python}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.PipelineMessage
import it.evadid.vm.conversion.neutral.{NeutralExpression, NeutralProgram, NeutralTree}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.conversion.layer.{ReplacementPattern, SameTypePattern}

/** Module 5: calls `language` writes for a shared built-in or library function ([[IntrinsicSpellings]]) become their
  * shared meaning, e.g. Java's `Math.pow(a, b)` becomes `a ** b` and Python's `math.sqrt(x)` the shared `sqrt(x)`. A
  * function or class the program defines itself shadows a spelling that names it.
  */
final case class ReadIntrinsicCalls(language: ProgrammingLanguage) extends SameTypePattern[NeutralProgram] {
  override val id = s"intrinsics-read-${language.name.toLowerCase}"

  override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
    s"$language's spellings of built-in and library calls become their shared meaning.",
    s"Die $language-Schreibweisen von eingebauten und Bibliotheksaufrufen werden ihre gemeinsame Bedeutung.")

  override def matchesPattern(ast: NeutralProgram): Boolean = replaced(ast) != ast

  override protected def astWithReplacement(in: NeutralProgram): NeutralProgram = replaced(in)

  override val inverter: Option[ReplacementPattern[NeutralProgram, NeutralProgram]] = None

  private def replaced(program: NeutralProgram): NeutralProgram = {
    val defined = program.subtree.collect {
      case definition: S.FunctionDef => definition.name
      case definition: S.ClassDef => definition.name
    }.toSet
    NeutralTree.rewriteExpressions(program) {
      case E.Member(E.Name("Math"), "PI") if language == Java && !defined("Math") => E.Call(Seq("pi"), Nil)
      case E.Member(E.Name("math"), "pi") if language == Python && !defined("math") => E.Call(Seq("pi"), Nil)
      case E.Name("pi") if language == Python && !defined("pi") => E.Call(Seq("pi"), Nil)
      case call @ E.Call(path, arguments) if IntrinsicSpellings.meaning(language, path, arguments, defined).nonEmpty =>
        IntrinsicSpellings.meaning(language, path, arguments, defined).get
    }
  }
}
