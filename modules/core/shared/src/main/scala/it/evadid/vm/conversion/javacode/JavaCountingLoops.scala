package it.evadid.vm.conversion.javacode

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeRepeatNr}
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}
import it.evadid.vm.conversion.layer.{GenericAstElement, PatternInfo}
import it.evadid.vm.conversion.neutral.NeutralCountingHead
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}

/** Java's counting loops, `for (int i = start; i < limit; i = i + 1)` once [[NormalizeJava]] has written out `i++`:
  * which loops the reader counts ([[header]]), how the writer bounds a loop ([[writtenExclusive]]), and where reading
  * and writing differ ([[writtenOtherwise]], reported by binding with the reader's head). The shared tree counts to an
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

  /** Relevant: written back, `i <= 9` reads `i < 10`. Reported by binding ([[writtenOtherwise]]), which knows the types. */
  val boundRewritten: PatternInfo = PatternInfo("java-counting-loop-bound", relevant = true,
    "A counting loop keeps the values it counts, not the form of its head: Java writes it back in its usual form (i <= 9 as i < 10, i < n + 1 as i <= n).",
    "Eine Zählschleife behält die Werte, die sie zählt, nicht die Form ihres Kopfes: Java schreibt sie in ihrer üblichen Form zurück (i <= 9 als i < 10, i < n + 1 als i <= n).")

  /** The shape of a loop's last value: a whole number, a whole-number expression `base` with a whole number added
    * (`n - 1` adds -1), or another expression.
    */
  enum EndShape {
    case Whole(value: Int)
    case Offset(base: BeExpression, amount: Int)
    case Other
  }

  /** A whole-number literal of the shared tree, possibly negated. */
  private[javacode] def wholeValue(value: BeExpression): Option[Int] = value match {
    case BeUseValue(BeDataValueLiteral(raw), _) => raw.toIntOption
    case call: BeFunctionCall if operator(call).contains("-") && call.arguments.size == 1 => wholeValue(call.arguments.head).map(-_)
    case _ => None
  }

  private def operator(call: BeFunctionCall): Option[String] =
    Option.when(call.isOperator)(call.funcDef.functionTypeInfo.displayName.universalInterpretation())

  def endShape(end: BeExpression): EndShape = (wholeValue(end), end) match {
    case (Some(value), _) => EndShape.Whole(value)
    case (_, call: BeFunctionCall) if call.arguments.size == 2 && call.arguments.head.staticInformationExpression.staticType == BeDataType.Int =>
      (operator(call), wholeValue(call.arguments(1))) match {
        case (Some("+"), Some(amount)) => EndShape.Offset(call.arguments.head, amount)
        case (Some("-"), Some(amount)) => EndShape.Offset(call.arguments.head, -amount)
        case _ => EndShape.Other
      }
    case _ => EndShape.Other
  }

  /** Whether Java writes `loop` counting down: Snap's two-way `for` can only be decided for whole-number bounds; with
    * computed bounds it counts up.
    */
  def down(loop: BeFor): Boolean = loop.direction match {
    case BeFor.Direction.Up => false
    case BeFor.Direction.Down => true
    case BeFor.Direction.Either => wholeValue(loop.start).zip(wholeValue(loop.end)).exists(_ > _)
  }

  /** Whether Java writes `loop` with the bound one step past its last value (`i < stop`, `i > stop` down) rather than
    * with the last value (`i <= end`, `i >= end`). As Java usually counts: up from 0 below a whole number (`i < 10`), and
    * below or above an expression that then adds less (`i < n` for the last value n - 1, `i > n` down for n + 1);
    * otherwise to the last value (`i <= 10` from 1, `i <= n`, `i >= 0`). A decimal counter is always written to its
    * last value, as the two forms differ for it.
    */
  def writtenExclusive(loop: BeFor): Boolean = loop.variable.variableType == BeDataType.Int && (endShape(loop.end) match {
    case EndShape.Whole(_) => !down(loop) && wholeValue(loop.start).contains(0)
    case EndShape.Offset(_, amount) => if down(loop) then amount > 0 else amount < 0
    case EndShape.Other => false
  })

  /** Whether Java writes the loop `bound` from a head written as `head` otherwise: a counting loop with the other form
    * of bound ([[writtenExclusive]]), a repetition (whose counter its body does not read) other than from 0 below the
    * number of passes by 1.
    */
  def writtenOtherwise(head: NeutralCountingHead, bound: BeExpression): Boolean = bound match {
    case _: BeRepeatNr => !(head.step == 1 && head.fromZero && head.exclusive)
    case loop: BeFor => head.exclusive != writtenExclusive(loop)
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
