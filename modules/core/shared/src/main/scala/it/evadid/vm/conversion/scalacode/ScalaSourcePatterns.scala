package it.evadid.vm.conversion.scalacode

import it.evadid.vm.conversion.intrinsics.OperatorIntrinsics
import it.evadid.vm.conversion.layer.{PatternId, Program, SameTypePattern}
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized}
import it.evadid.vm.diagnostics.CodeLocation
import it.evadid.vm.naming.SourceNames

/** A pattern on every module of a Normalized Scala program, rewriting its tree bottom-up ([[ScalaAstRewrite]]). */
private[conversion] sealed abstract class ScalaTreePattern(override val id: String, override val relevant: Boolean)
  extends SameTypePattern[Program[ScalaUnit[Normalized]]] {
  protected val step: PatternId = PatternId(id)

  protected val rewrite: PartialFunction[ScalaAstElement[Normalized], ScalaAstElement[Normalized]]

  override def matchesPattern(ast: Program[ScalaUnit[Normalized]]): Boolean = replacedLocations(ast).nonEmpty

  override protected def astWithReplacement(in: Program[ScalaUnit[Normalized]]): Program[ScalaUnit[Normalized]] =
    in.map(unit => ScalaAstRewrite[Normalized, ScalaUnit[Normalized]](unit)(rewrite))

  override def replacedLocations(ast: Program[ScalaUnit[Normalized]]): Seq[CodeLocation] =
    ast.subtree.collect { case node: ScalaAstElement[Normalized] @unchecked if rewrite.isDefinedAt(node) => node.origin.location }.toSeq
}

/** An object whose `main(args: Array[String])` starts the program, `object Main { … }`, holds the program's functions and
  * variables: its members become the module's, its `main` the function marked `@main`, and `Main.x` is `x`. Relevant:
  * written back, the program has `@main def main()` and no object. An object with other statements or a superclass stays.
  */
private[conversion] object MainObjectToModule extends ScalaTreePattern("scala-main-object-to-module", relevant = true) {
  private def started(member: ScalaStatement[Normalized]): Option[ScalaFunctionDef[Normalized]] = member match {
    case function: ScalaFunctionDef[Normalized] if function.name == SourceNames.entryFunction && function.parameters.forall(_.scalaType.spelling == "Array[String]") &&
      function.parameters.size == 1 && !mentions(function, function.parameters.head.name) => Some(function)
    case _ => None
  }

  private def mentions(function: ScalaFunctionDef[Normalized], name: String): Boolean = function.body.exists(_.subtree.exists {
    case ScalaName(_, `name`) => true
    case _ => false
  })

  /** The members of `statement` as the module's, if it is such an object. */
  private def members(statement: ScalaStatement[Normalized]): Option[Vector[ScalaStatement[Normalized]]] = statement match {
    case owner: ScalaClassDef[Normalized] if owner.kind == ScalaClassKind.Object && owner.parents.isEmpty && owner.modifiers.isEmpty && owner.members.forall {
      case _: ScalaVariableDef[?] | _: ScalaFunctionDef[?] | _: ScalaClassDef[?] | _: ScalaComment[?] => true
      case _ => false
    } && owner.members.exists(started(_).nonEmpty) => Some(owner.members.map(member => started(member).fold(member)(start =>
      start.copy(origin = start.origin.replacedBy(step), lists = Vector(Vector.empty), annotations = Vector(ScalaAnnotation.Main)))))
    case _ => None
  }

  override def replacedLocations(ast: Program[ScalaUnit[Normalized]]): Seq[CodeLocation] =
    ast.globalCode.flatMap(_.statements.filter(members(_).nonEmpty).map(_.origin.location))

  override protected val rewrite: PartialFunction[ScalaAstElement[Normalized], ScalaAstElement[Normalized]] = {
    case unit: ScalaUnit[Normalized] if unit.statements.exists(members(_).nonEmpty) =>
      val objects = unit.statements.collect { case owner: ScalaClassDef[Normalized] if members(owner).nonEmpty => owner.name }.toSet
      val opened = unit.copy(statements = unit.statements.flatMap(statement => members(statement).getOrElse(Vector(statement))))
      ScalaAstRewrite[Normalized, ScalaUnit[Normalized]](opened) {
        case ScalaMember(origin, ScalaName(_, owner), name) if objects(owner) => ScalaName(origin.replacedBy(step), name)
        case call@ScalaCall(origin, Some(ScalaName(_, owner)), _, _, _, _) if objects(owner) => call.copy(origin = origin.replacedBy(step), receiver = None)
      }
  }
}

/** Parentheses the writer leaves out: around a name, literal, call or other primary, around a whole value (an
  * initializer, argument or condition) and around an arithmetic operation that binds tightly enough where it stands
  * ([[OperatorIntrinsics.bare]]). Elsewhere around an operation they stay. Relevant: written back without them.
  */
private[conversion] object RedundantParenthesesLeftOut extends ScalaTreePattern("scala-redundant-parentheses-left-out", relevant = true) {
  private type Expression = ScalaExpression[Normalized]

  private def primary(value: Expression): Boolean = value match {
    case _: ScalaLiteral[?] | _: ScalaName[?] | _: ScalaThis[?] | _: ScalaParenthesized[?] | _: ScalaCall[?] | _: ScalaApply[?] | _: ScalaMember[?] => true
    case _ => false
  }

  private def alone(value: ScalaAstElement[Normalized]): ScalaAstElement[Normalized] = value match {
    case ScalaParenthesized(_, inner) => inner
    case _ => value
  }

  private def operand(value: Expression, binary: Option[(String, Int)] = None): Expression = value match {
    case ScalaParenthesized(_, inner) if primary(inner) => inner
    case ScalaParenthesized(_, inner@ScalaBinary(_, _, operator, _)) if binary.exists((symbol, index) => OperatorIntrinsics.bare(symbol, index, operator)) => inner
    case _ => value
  }

  private def leftOut(node: ScalaAstElement[Normalized]): ScalaAstElement[Normalized] = node match {
    case value: ScalaBinary[Normalized] => value.copy(left = operand(value.left, Some(value.operator -> 0)), right = operand(value.right, Some(value.operator -> 1)))
    case value: ScalaUnary[Normalized] => value.copy(operand = operand(value.operand))
    case value: ScalaMember[Normalized] => value.copy(receiver = operand(value.receiver))
    case value: ScalaCall[Normalized] => value.copy(receiver = value.receiver.map(operand(_)), arguments = value.arguments.map(alone(_).asInstanceOf[Expression]))
    case value: ScalaApply[Normalized] => value.copy(receiver = operand(value.receiver), arguments = value.arguments.map(alone(_).asInstanceOf[Expression]))
    case _ => ScalaAstRewrite.children(node, alone)
  }

  override protected val rewrite: PartialFunction[ScalaAstElement[Normalized], ScalaAstElement[Normalized]] =
    Function.unlift(node => Some(leftOut(node)).filter(_ != node))
}

/** A character literal, `'a'`, is read as the text `"a"` ([[ScalaToNeutral]] lowers it so), as Java's is
  * ([[it.evadid.vm.conversion.javacode.CharacterLiteralsToTexts]]). This pattern only reports it at the literal, with a
  * warning that the program may behave otherwise: Scala computes with a character's code (`'a' + 1` is 98).
  */
private[conversion] object CharacterLiteralsToTexts extends SameTypePattern[Program[ScalaUnit[Adjusted]]] {
  override val id = "scala-character-literal-to-text"
  override val relevant = true

  override def matchesPattern(ast: Program[ScalaUnit[Adjusted]]): Boolean = replacedLocations(ast).nonEmpty

  override protected def astWithReplacement(in: Program[ScalaUnit[Adjusted]]): Program[ScalaUnit[Adjusted]] = in

  override def replacedLocations(ast: Program[ScalaUnit[Adjusted]]): Seq[CodeLocation] = ast.subtree.collect {
    case literal: ScalaLiteral[?] if literal.kind == ScalaLiteralKind.Character => literal.origin.location
  }.toSeq
}
