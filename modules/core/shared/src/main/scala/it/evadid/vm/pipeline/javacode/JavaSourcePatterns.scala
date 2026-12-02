package it.evadid.vm.pipeline.javacode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.pipeline.PipelineMessage
import it.evadid.vm.pipeline.ast.Program
import it.evadid.vm.pipeline.patterns.{ReplacementPattern, SameTypePattern}

/** Module 4: a pattern on every module of a Java program, rewriting its tree bottom-up ([[JavaAstRewrite]]). */
sealed abstract class JavaTreePattern(override val id: String, english: String, german: String)
    extends SameTypePattern[Program[JavaCompilationUnit]] {
  override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(english, german)

  /** The rewrite of one node; nodes it does not match stay as they are. */
  protected def rewrite: PartialFunction[JavaAstElement, JavaAstElement]

  override def matchesPattern(ast: Program[JavaCompilationUnit]): Boolean = ast.subtree.exists {
    case node: JavaAstElement => rewrite.isDefinedAt(node)
    case _ => false
  }

  override protected def astWithReplacement(in: Program[JavaCompilationUnit]): Program[JavaCompilationUnit] =
    in.map(unit => JavaAstRewrite(unit)(rewrite))

  override def replacedSpans(ast: Program[JavaCompilationUnit]): Seq[SourceSpan] =
    ast.subtree.collect { case node: JavaAstElement if rewrite.isDefinedAt(node) => node.span }.toSeq

  /** Printers write Java's own spelling ([[it.evadid.vm.conversion.expressionjava]]); the write pipeline will. */
  override val inverter: Option[ReplacementPattern[Program[JavaCompilationUnit], Program[JavaCompilationUnit]]] = None
}

/** `x op= y` is `x = x op y`, as a statement and in a loop's update. Compound division and remainder stay: whether they
  * keep Java's meaning depends on the operands' widths, which the lowering knows.
  */
object ExpandCompoundAssignments extends JavaTreePattern("java-expand-compound-assignments",
    "A compound assignment x op= y becomes x = x op y.", "Eine Zuweisung x op= y wird x = x op y.") {
  private def expandable(operator: Option[JavaBinaryOperator]) =
    operator.exists(value => value != JavaBinaryOperator.Divide && value != JavaBinaryOperator.Remainder)

  override protected val rewrite: PartialFunction[JavaAstElement, JavaAstElement] = {
    case JavaAssignment(span, target, operator, value) if expandable(operator) =>
      JavaAssignment(span, target, None, JavaBinary(span, target, operator.get, value))
    case JavaAssignmentExpression(span, target, operator, value) if expandable(operator) =>
      JavaAssignmentExpression(span, target, None, JavaBinary(span, target, operator.get, value))
  }
}

/** `i++` and `--i` as a statement or a loop's update are `i = i + 1` and `i = i - 1`; inside other expressions they
  * have no shared form.
  */
object ExpandIncrements extends JavaTreePattern("java-expand-increments",
    "An increment i++ becomes i = i + 1.", "Ein Inkrement i++ wird i = i + 1.") {
  private def assignable(target: JavaExpression) = target match {
    case _: JavaName | _: JavaFieldAccess | _: JavaSubscript => true
    case _ => false
  }

  private def changed(update: JavaUpdate): JavaBinary =
    JavaBinary(update.span, update.operand, if update.increment then JavaBinaryOperator.Plus else JavaBinaryOperator.Minus,
      JavaLiteral(update.span, JavaLiteralKind.Integer, "1"))

  override protected val rewrite: PartialFunction[JavaAstElement, JavaAstElement] = {
    case JavaExpressionStatement(span, update: JavaUpdate) if assignable(update.operand) =>
      JavaAssignment(span, update.operand, None, changed(update))
    case loop: JavaFor if loop.update.exists { case update: JavaUpdate => assignable(update.operand); case _ => false } =>
      loop.copy(update = loop.update.map {
        case update: JavaUpdate if assignable(update.operand) => JavaAssignmentExpression(update.span, update.operand, None, changed(update))
        case other => other
      })
  }
}

/** The text comparisons Java writes as methods are the shared operators: `a.equals(b)` is `a == b`, `!a.equals(b)`
  * is `a != b`, and `s.isEmpty()` is `s == ""` (`!s.isEmpty()` is `s != ""`).
  */
object TextComparisonsToOperators extends JavaTreePattern("java-text-comparisons-to-operators",
    "Text comparisons with equals and isEmpty become == and !=.", "Textvergleiche mit equals und isEmpty werden == und !=.") {
  private def comparison(value: JavaExpression): Option[(JavaExpression, JavaExpression)] = value match {
    case JavaMethodCall(_, Some(receiver), "equals", Vector(other), _, _) => Some(receiver -> other)
    case JavaMethodCall(span, Some(receiver), "isEmpty", Vector(), _, _) => Some(receiver -> JavaLiteral(span, JavaLiteralKind.Text, "\"\""))
    case _ => None
  }

  // The rewrite runs bottom-up: a negation sees its comparison already rewritten. Source cannot negate an unparenthesized
  // comparison (`!a == b` negates `a`), so a negated comparison here was a negated method call.
  override protected val rewrite: PartialFunction[JavaAstElement, JavaAstElement] = {
    case JavaBinary(span, JavaMethodCall(_, Some(left), "compareTo", Vector(right), _, _), operator,
        JavaLiteral(_, JavaLiteralKind.Integer, "0")) if Set(JavaBinaryOperator.Less, JavaBinaryOperator.LessEqual,
          JavaBinaryOperator.Greater, JavaBinaryOperator.GreaterEqual)(operator) => JavaBinary(span, left, operator, right)
    case JavaUnary(span, JavaUnaryOperator.Not, JavaBinary(_, left, JavaBinaryOperator.Equal, right)) =>
      JavaBinary(span, left, JavaBinaryOperator.NotEqual, right)
    case call: JavaMethodCall if comparison(call).nonEmpty =>
      val (left, right) = comparison(call).get
      JavaBinary(call.span, left, JavaBinaryOperator.Equal, right)
  }
}
