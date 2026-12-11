package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{GenericAstElement, PipelineLocation, PipelineMessage, Program, SameTypePattern}
import it.evadid.vm.conversion.layer.Phase.Normalized

/** Java's counting loops, `for (int i = start; i < limit; i = i + 1)` once [[NormalizeJava]] has written out `i++`:
  * which loops the reader counts ([[header]]), how the writer bounds a loop ([[exclusive]]), and where reading and
  * writing differ ([[CountingLoopBounds]]). The shared tree counts to an inclusive end, so Java's two forms of a bound
  * (`i < 10`, `i <= 9`) read alike and are written in one.
  */
private[conversion] object JavaCountingLoops {
  /** A counting loop's head: the counter's declaration and start, the comparison with its limit and the whole-number step. */
  final case class Header[P](declaration: JavaVariableDeclaration[P], start: JavaExpression[P], comparison: JavaBinaryOperator,
      limit: JavaExpression[P], step: Int) {
    def counter: String = declaration.name
    def up: Boolean = step > 0
    /** Whether the limit is one step past the last value (`i < n`, `i > n`) rather than the last value (`i <= n`). */
    def exclusive: Boolean = comparison == JavaBinaryOperator.Less || comparison == JavaBinaryOperator.Greater
  }

  private val comparisons = Set(JavaBinaryOperator.Less, JavaBinaryOperator.LessEqual, JavaBinaryOperator.Greater, JavaBinaryOperator.GreaterEqual)

  /** The head of a loop that counts by a whole step towards its limit, when its body changes neither the counter nor
    * what the limit reads.
    */
  def header[P](loop: JavaFor[P]): Option[Header[P]] = loop match {
    case JavaFor(_, Vector(declaration @ JavaVariableDeclaration(_, counter, _, _, Some(start), _, _, _, _)),
        Some(JavaBinary(_, JavaName(_, compared), comparison, limit)), Vector(update), body)
        if compared == counter && comparisons(comparison) =>
      val step = update match {
        case JavaAssignmentExpression(_, JavaName(_, `counter`),
            JavaBinary(_, JavaName(_, `counter`), operator @ (JavaBinaryOperator.Plus | JavaBinaryOperator.Minus), amount)) =>
          wholeNumber(amount).map(value => if operator == JavaBinaryOperator.Plus then value else -value)
        case _ => None
      }
      val ascending = comparison == JavaBinaryOperator.Less || comparison == JavaBinaryOperator.LessEqual
      val stable = !assigned(body).exists(name => name == counter || mentions(limit, name))
      step.filter(value => value != 0 && (value > 0) == ascending && stable).map(Header(declaration, start, comparison, limit, _))
    case _ => None
  }

  /** The shape of a loop's last value: a whole number, an expression with a whole number added (`n - 1` adds -1), or
    * another expression.
    */
  enum EndShape {
    case Whole(value: Int)
    case Offset(amount: Int)
    case Other

    /** This end moved by `amount`, folded as the shared tree folds it (`n + 1` moved by -1 is `n`). */
    def moved(amount: Int): EndShape = this match {
      case Whole(value) => Whole(value + amount)
      case Offset(added) => if added + amount == 0 then Other else Offset(added + amount)
      case Other => if amount == 0 then Other else Offset(amount)
    }
  }

  /** Whether Java writes a loop over a whole-number counter to a last value of `shape` with the bound one step past it
    * (`i < stop`, `i > stop` down) rather than with the last value (`i <= end`, `i >= end`). As Java usually counts: up
    * from 0 below a whole number (`i < 10`), and below or above an expression that then adds less (`i < n` for the last
    * value n - 1, `i > n` down for n + 1); otherwise to the last value (`i <= 10` from 1, `i <= n`, `i >= 0`). A decimal
    * counter is always written to its last value, as the two forms differ for it.
    */
  def exclusive(shape: EndShape, up: Boolean, fromZero: Boolean, wholeCounter: Boolean): Boolean = wholeCounter && (shape match {
    case EndShape.Whole(_) => up && fromZero
    case EndShape.Offset(amount) => if up then amount < 0 else amount > 0
    case EndShape.Other => false
  })

  /** The value of a whole-number literal, possibly negated or parenthesized. */
  def wholeNumber(value: JavaExpression[?]): Option[Int] = value match {
    case JavaLiteral(_, JavaLiteralKind.Integer, raw) => raw.toIntOption
    case JavaUnary(_, JavaUnaryOperator.Negate, operand) => wholeNumber(operand).map(-_)
    case JavaUnary(_, JavaUnaryOperator.Plus, operand) => wholeNumber(operand)
    case JavaParenthesized(_, inner) => wholeNumber(inner)
    case _ => None
  }

  /** The shape of `limit` as written. */
  def shape(limit: JavaExpression[?]): EndShape = (limit, wholeNumber(limit)) match {
    case (_, Some(value)) => EndShape.Whole(value)
    case (JavaParenthesized(_, inner), _) => shape(inner)
    case (JavaBinary(_, _, operator @ (JavaBinaryOperator.Plus | JavaBinaryOperator.Minus), JavaLiteral(_, JavaLiteralKind.Integer, raw)), _)
        if raw.toIntOption.nonEmpty => EndShape.Offset(if operator == JavaBinaryOperator.Plus then raw.toInt else -raw.toInt)
    case _ => EndShape.Other
  }

  def mentions(node: GenericAstElement, name: String): Boolean = node.subtree.exists {
    case JavaName(_, `name`) => true
    case _ => false
  }

  /** The variable a target assigns: `x`, `this.x` and `xs[i]` assign `x`, `x` and `xs`. */
  def assignedName(target: JavaExpression[?]): Option[String] = target match {
    case JavaName(_, name) => Some(name)
    case JavaFieldAccess(_, _, name) => Some(name)
    case JavaSubscript(_, receiver, _) => assignedName(receiver)
    case _ => None
  }

  /** Names a statement assigns, including increments, also inside its unsupported parts. */
  def assigned(node: GenericAstElement): Set[String] = node.subtree.flatMap {
    case JavaUnsupportedStatement(_, _, original) => assigned(original)
    case JavaUnsupportedExpression(_, _, original) => assigned(original)
    case JavaAssignment(_, target, _) => assignedName(target)
    case JavaAssignmentExpression(_, target, _) => assignedName(target)
    case JavaUpdate(_, target, _, _) => assignedName(target)
    case _ => None
  }.toSet

  /** Whether Java writes `loop` back with another head: the shared tree keeps a loop's last value, not its form of bound
    * ([[exclusive]]), and repeats a loop whose counter its body does not read ([[it.evadid.vm.conversion.neutral.NeutralStatement.countingLoop]]),
    * which Java writes counting from 0 below the number of passes. Steps other than ±1 become while loops, not
    * considered here. An expression's whole-number type is not known here: a limit `n - 1` counts as whole.
    */
  def writtenOtherwise[P](loop: JavaFor[P]): Boolean = header(loop).exists { head =>
    val fromZero = wholeNumber(head.start).contains(0)
    val end = if head.exclusive then shape(head.limit).moved(-head.step) else shape(head.limit)
    val passesKnown = wholeNumber(head.start).nonEmpty && end.isInstanceOf[EndShape.Whole]
    val repeated = !mentions(loop.body, head.counter) && (passesKnown || (head.step == 1 && fromZero))
    if repeated then !(head.step == 1 && fromZero && head.comparison == JavaBinaryOperator.Less)
    else head.step.abs == 1 &&
      head.exclusive != exclusive(end, head.up, fromZero, JavaNumericWidths.isIntegral(head.declaration.javaType))
  }
}

/** Reports the counting loops Java writes back with another head ([[JavaCountingLoops.writtenOtherwise]]): `i <= 9`
  * as `i < 10`, `i < n + 1` as `i <= n`, a loop whose counter its body does not read from 0. Relevant: written back.
  * The tree stays as it is; the reader reads both forms alike.
  */
private[conversion] object CountingLoopBounds extends SameTypePattern[Program[JavaCompilationUnit[Normalized]]] {
  override val id = "java-counting-loop-bound"
  override val relevant = true
  override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
    "A counting loop keeps its last value, not the form of its bound: Java writes it back in its usual form (i <= 9 as i < 10, i < n + 1 as i <= n).",
    "Eine Zählschleife behält ihren letzten Wert, nicht die Form ihrer Grenze: Java schreibt sie in ihrer üblichen Form zurück (i <= 9 als i < 10, i < n + 1 als i <= n).")

  private def loops(ast: Program[JavaCompilationUnit[Normalized]]): Seq[JavaFor[Normalized]] = ast.subtree.collect {
    case loop: JavaFor[Normalized] @unchecked if JavaCountingLoops.writtenOtherwise(loop) => loop
  }.toSeq

  override def matchesPattern(ast: Program[JavaCompilationUnit[Normalized]]): Boolean = loops(ast).nonEmpty

  override protected def astWithReplacement(in: Program[JavaCompilationUnit[Normalized]]): Program[JavaCompilationUnit[Normalized]] = in

  override def replacedLocations(ast: Program[JavaCompilationUnit[Normalized]]): Seq[PipelineLocation] =
    loops(ast).map(loop => PipelineLocation.of(loop.origin))
}
