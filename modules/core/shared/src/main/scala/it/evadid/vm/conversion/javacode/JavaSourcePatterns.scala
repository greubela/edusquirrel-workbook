package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.conversion.layer.{PipelineLocation, PipelineMessage, PipelineStepId}
import it.evadid.vm.conversion.layer.Program
import it.evadid.vm.conversion.layer.{ReplacementPattern, SameTypePattern}
import it.evadid.vm.conversion.layer.Phase.Normalized

/** Module 4: a pattern on every module of a Normalized Java program, rewriting its tree bottom-up ([[JavaAstRewrite]]).
  * Shorthand assignments are normalized before ([[NormalizeJava]]).
  */
sealed abstract class JavaTreePattern(override val id: String, english: String, german: String)
    extends SameTypePattern[Program[JavaCompilationUnit[Normalized]]] {
  override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(english, german)

  /** The step that applies this pattern: the origin of the nodes it creates. */
  protected val step: PipelineStepId = PipelineStepId(id)

  /** The rewrite of one node; nodes it does not match stay as they are. */
  protected def rewrite: PartialFunction[JavaAstElement[Normalized], JavaAstElement[Normalized]]

  override def matchesPattern(ast: Program[JavaCompilationUnit[Normalized]]): Boolean = ast.subtree.exists {
    case node: JavaAstElement[Normalized] @unchecked => rewrite.isDefinedAt(node)
    case _ => false
  }

  override protected def astWithReplacement(in: Program[JavaCompilationUnit[Normalized]]): Program[JavaCompilationUnit[Normalized]] =
    in.map(unit => JavaAstRewrite[Normalized, JavaCompilationUnit[Normalized]](unit)(rewrite))

  override def replacedLocations(ast: Program[JavaCompilationUnit[Normalized]]): Seq[PipelineLocation] =
    ast.subtree.collect { case node: JavaAstElement[Normalized] @unchecked if rewrite.isDefinedAt(node) => PipelineLocation.of(node.origin) }.toSeq

  /** Printers write Java's own spelling ([[it.evadid.vm.conversion.expressionjava]]); the write pipeline will. */
  override val inverter: Option[ReplacementPattern[Program[JavaCompilationUnit[Normalized]], Program[JavaCompilationUnit[Normalized]]]] = None
}

/** The text comparisons Java writes as methods are the shared operators: `a.equals(b)` is `a == b`, `!a.equals(b)`
  * is `a != b`, and `s.isEmpty()` is `s == ""` (`!s.isEmpty()` is `s != ""`).
  */
object TextComparisonsToOperators extends JavaTreePattern("java-text-comparisons-to-operators",
    "Text comparisons with equals and isEmpty become == and !=.", "Textvergleiche mit equals und isEmpty werden == und !=.") {
  private def comparison(value: JavaExpression[Normalized]): Option[(JavaExpression[Normalized], JavaExpression[Normalized])] = value match {
    case JavaMethodCall(_, Some(receiver), "equals", Vector(other), _, _) => Some(receiver -> other)
    case JavaMethodCall(origin, Some(receiver), "isEmpty", Vector(), _, _) => Some(receiver -> JavaLiteral(origin.replacedBy(step), JavaLiteralKind.Text, "\"\""))
    case _ => None
  }

  // The rewrite runs bottom-up: a negation sees its comparison already rewritten. Source cannot negate an unparenthesized
  // comparison (`!a == b` negates `a`), so a negated comparison here was a negated method call.
  override protected val rewrite: PartialFunction[JavaAstElement[Normalized], JavaAstElement[Normalized]] = {
    case JavaBinary(origin, JavaMethodCall(_, Some(left), "compareTo", Vector(right), _, _), operator,
        JavaLiteral(_, JavaLiteralKind.Integer, "0")) if Set(JavaBinaryOperator.Less, JavaBinaryOperator.LessEqual,
          JavaBinaryOperator.Greater, JavaBinaryOperator.GreaterEqual)(operator) => JavaBinary(origin.replacedBy(step), left, operator, right)
    case JavaUnary(origin, JavaUnaryOperator.Not, JavaBinary(_, left, JavaBinaryOperator.Equal, right)) =>
      JavaBinary(origin.replacedBy(step), left, JavaBinaryOperator.NotEqual, right)
    case call: JavaMethodCall[Normalized] if comparison(call).nonEmpty =>
      val (left, right) = comparison(call).get
      JavaBinary(call.origin.replacedBy(step), left, JavaBinaryOperator.Equal, right)
  }
}
