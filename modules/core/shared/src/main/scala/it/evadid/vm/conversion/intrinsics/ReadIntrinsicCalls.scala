package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Java, ProgrammingLanguage, Python}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.PipelineMessage
import it.evadid.vm.conversion.neutral.{NeutralExpression, NeutralFunctionKind, NeutralProgram, NeutralTree}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.conversion.layer.SameTypePattern

/** Module 5: calls `language` writes for a shared built-in or library function ([[IntrinsicSpellings]]) become their
  * shared meaning, e.g. Java's `Math.pow(a, b)` becomes `a ** b` and Python's `math.sqrt(x)` the shared `sqrt(x)`. A
  * function or class the program defines itself shadows a spelling that names it; a method does not, as it is called
  * through its class or instance (a class `math`'s method `pow` leaves Python's `pow(a, b)` the built-in).
  */
private[conversion] final case class ReadIntrinsicCalls(language: ProgrammingLanguage) extends SameTypePattern[NeutralProgram] {
  override val id = s"intrinsics-read-${language.name.toLowerCase}"

  /** Relevant: a meaning is written back in the language's one spelling, which may differ from the one read (Python's
    * `pow(a, b)` as `a ** b`, Java's `java.util.Map.of` as `Map.of`).
    */
  override val relevant: Boolean = true

  override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
    s"$language's spellings of built-in and library calls become their shared meaning.",
    s"Die $language-Schreibweisen von eingebauten und Bibliotheksaufrufen werden ihre gemeinsame Bedeutung.", s"Les écritures $language des appels intégrés et de bibliothèque prennent leur signification commune.")

  override def matchesPattern(ast: NeutralProgram): Boolean = replaced(ast) != ast

  override protected def astWithReplacement(in: NeutralProgram): NeutralProgram = replaced(in)


  private def replaced(program: NeutralProgram): NeutralProgram = {
    val defined = program.subtree.collect {
      case definition: S.FunctionDef if definition.kind == NeutralFunctionKind.Function => definition.name
      case definition: S.ClassDef => definition.name
    }.toSet
    NeutralTree.rewriteExpressions(program) {
      case E.Member(E.Name("Math"), "PI") if language == Java && !defined("Math") => E.Call(Seq("pi"), Nil)
      case E.Member(E.Name("math"), "pi") if language == Python && !defined("math") => E.Call(Seq("pi"), Nil)
      case E.Name("pi") if language == Python && !defined("pi") => E.Call(Seq("pi"), Nil)
      case call@E.Call(path, arguments) if IntrinsicSpellings.meaning(language, path, arguments, defined).nonEmpty =>
        IntrinsicSpellings.meaning(language, path, arguments, defined).get
    }
  }
}
