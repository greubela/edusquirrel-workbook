package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.MessageText

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.Messages
import it.evadid.vm.conversion.layer.PipelineSteps
import it.evadid.vm.conversion.neutral.{NeutralExpression, NeutralFunctionKind, NeutralProgram, NeutralTree}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.conversion.layer.SameTypePattern

/** Module 5: calls `language` writes for a shared built-in or library function ([[IntrinsicSpellings]]) become their
  * shared meaning, e.g. Java's `Math.pow(a, b)` becomes `a ** b` and Python's `math.sqrt(x)` the shared `sqrt(x)`;
  * constants written as names or fields ([[IntrinsicField]]: `Math.PI`, `HIGH`) become calls without arguments. A
  * function or class the program defines itself shadows a spelling that names it; a method does not, as it is called
  * through its class or instance (a class `math`'s method `pow` leaves Python's `pow(a, b)` the built-in).
  */
private[conversion] final case class ReadIntrinsicCalls(language: ProgrammingLanguage) extends SameTypePattern[NeutralProgram] {
  override val id = s"intrinsics-read-${PipelineSteps.languagePrefix(language)}"

  /** Relevant: a meaning is written back in the language's one spelling, which may differ from the one read (Python's
    * `pow(a, b)` as `a ** b`, Java's `java.util.Map.of` as `Map.of`).
    */
  override val relevant: Boolean = true

  override val patternDescription: MessageText = Messages("Pattern-intrinsics-read", Messages.code(language.toString))

  override def matchesPattern(ast: NeutralProgram): Boolean = replaced(ast) != ast

  override protected def astWithReplacement(in: NeutralProgram): NeutralProgram = replaced(in)


  private def replaced(program: NeutralProgram): NeutralProgram = {
    val defined = program.subtree.collect {
      case definition: S.FunctionDef if definition.kind == NeutralFunctionKind.Function => definition.name
      case definition: S.ClassDef => definition.name
    }.toSet

    /** A constant the language writes as a name or field ([[IntrinsicField]]) as its call, unless `defined` shadows it. */
    object Constant {
      def unapply(value: NeutralExpression): Option[NeutralExpression] = written(value)
        .flatMap(IntrinsicSpellings.field(language, _)).filter(field => field.path.headOption.forall(name => !defined(name))).map(field => E.Call(field.meaning, Nil))
    }

    NeutralTree.rewriteExpressions(program) {
      case Constant(call) => call
      case call@E.Call(path, arguments) if IntrinsicSpellings.meaning(language, path, arguments, defined).nonEmpty =>
        IntrinsicSpellings.meaning(language, path, arguments, defined).get
    }
  }

  /** A name or a member of a name as its path, as constants are written ([[IntrinsicField]]). */
  private def written(value: NeutralExpression): Option[Seq[String]] = value match {
    case E.Name(name) => Some(Seq(name))
    case E.Member(E.Name(owner), name) => Some(Seq(owner, name))
    case _ => None
  }
}
