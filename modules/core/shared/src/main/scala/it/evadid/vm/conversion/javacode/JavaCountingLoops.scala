package it.evadid.vm.conversion.javacode

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeRepeatNr}
import it.evadid.vm.conversion.cfamily.CountingLoops
import it.evadid.vm.conversion.layer.{GenericAstElement, PatternInfo}
import it.evadid.vm.conversion.neutral.NeutralCountingHead

/** Java's counting loops, `for (int i = start; i < limit; i = i + 1)` once [[NormalizeJava]] has written out `i++`:
  * which loops the reader counts ([[header]]), and where reading and writing ([[CountingLoops]]) differ
  * ([[writtenOtherwise]], reported by binding with the reader's head). The shared tree counts to an
  * inclusive end, so Java's two forms of a bound (`i < 10`, `i <= 9`) read alike and are written in one.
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
    case JavaFor(_, Vector(declaration@JavaVariableDeclaration(_, counter, _, _, Some(start), _, _, _, _)),
      Some(JavaBinary(_, JavaName(_, compared), comparison, limit)), Vector(update), body)
      if compared == counter && comparisons(comparison) =>
      val step = update match {
        case JavaAssignmentExpression(_, JavaName(_, `counter`),
          JavaBinary(_, JavaName(_, `counter`), operator@(JavaBinaryOperator.Plus | JavaBinaryOperator.Minus), amount)) =>
          wholeNumber(amount).map(value => if operator == JavaBinaryOperator.Plus then value else -value)
        case _ => None
      }
      val ascending = comparison == JavaBinaryOperator.Less || comparison == JavaBinaryOperator.LessEqual
      val stable = !assigned(body).exists(name => name == counter || mentions(limit, name))
      step.filter(value => value != 0 && (value > 0) == ascending && stable).map(Header(declaration, start, comparison, limit, _))
    case _ => None
  }

  /** Relevant: written back, `i <= 9` reads `i < 10`. Reported by binding ([[writtenOtherwise]]), which knows the types. */
  val boundRewritten: PatternInfo = PatternInfo("java-counting-loop-bound", relevant = true)

  /** Whether Java writes the loop `bound` from a head written as `head` otherwise: a counting loop with the other form
    * of bound ([[CountingLoops.writtenExclusive]]), a repetition (whose counter its body does not read) other than from 0 below the
    * number of passes by 1.
    */
  def writtenOtherwise(head: NeutralCountingHead, bound: BeExpression): Boolean = bound match {
    case _: BeRepeatNr => !(head.step == 1 && head.fromZero && head.exclusive)
    case loop: BeFor => head.exclusive != CountingLoops.writtenExclusive(loop)
    case _ => false
  }

  /** The value of a whole-number literal, possibly negated or parenthesized. */
  def wholeNumber(value: JavaExpression[?]): Option[Int] = value match {
    case JavaLiteral(_, JavaLiteralKind.Integer, raw) => raw.toIntOption
    case JavaUnary(_, JavaUnaryOperator.Negate, operand) => wholeNumber(operand).map(-_)
    case JavaUnary(_, JavaUnaryOperator.Plus, operand) => wholeNumber(operand)
    case JavaParenthesized(_, inner) => wholeNumber(inner)
    case _ => None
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
}
