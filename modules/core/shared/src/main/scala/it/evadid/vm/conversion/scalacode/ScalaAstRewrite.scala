package it.evadid.vm.conversion.scalacode

import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.layer.UpToNormalized

/** Rewrites a Scala tree of one phase bottom-up, as [[it.evadid.vm.conversion.javacode.JavaAstRewrite]] does Java's:
  * every node's children are rewritten before the node itself, keeping its category and phase.
  */
private[conversion] object ScalaAstRewrite {
  def apply[P, T <: ScalaAstElement[P]](node: T)(rewrite: PartialFunction[ScalaAstElement[P], ScalaAstElement[P]]): T = {
    def go[A <: ScalaAstElement[P]](value: A): A = rewrite.applyOrElse(children(value, go), identity).asInstanceOf[A]

    go(node)
  }

  /** `node` with each child replaced by `rewritten(that child)`. */
  def children[P](node: ScalaAstElement[P], rewritten: ScalaAstElement[P] => ScalaAstElement[P]): ScalaAstElement[P] = node match {
    case _: ScalaUnsupportedStatement | _: ScalaUnsupportedExpression => node
    case _ => structure(node, new ScalaPhaseChange[P, P] {
      override def statement(value: ScalaStatement[P]): ScalaStatement[P] = rewritten(value).asInstanceOf[ScalaStatement[P]]

      override def expression(value: ScalaExpression[P]): ScalaExpression[P] = rewritten(value).asInstanceOf[ScalaExpression[P]]

      override def part(value: ScalaAstElement[P]): ScalaAstElement[P] = rewritten(value)
    })
  }

  /** `node` with each child replaced through `change`, in `change`'s target phase. The phases are phantom types, so one
    * structural map, written for Parsed, serves every phase; the typed entries of [[ScalaPhaseChange]] guard which node
    * may reach which phase. The unsupported nodes, which Parsed does not hold, are left to [[children]].
    */
  private[scalacode] def structure[P, Q](node: ScalaAstElement[P], change: ScalaPhaseChange[P, Q]): ScalaAstElement[Q] = {
    val parsed = change.asInstanceOf[ScalaPhaseChange[Parsed, Parsed]]

    def part[A <: ScalaAstElement[Parsed]](value: A): A = parsed.part(value).asInstanceOf[A]

    def e(value: ScalaExpression[Parsed]): ScalaExpression[Parsed] = parsed.expression(value)

    def s(value: ScalaStatement[Parsed]): ScalaStatement[Parsed] = parsed.statement(value)

    val mapped: ScalaAstElement[Parsed] = node.asInstanceOf[ScalaAstElement[Parsed]] match {
      case value: ScalaUnit[Parsed] => value.copy(statements = value.statements.map(s))
      case value: ScalaBlock[Parsed] => value.copy(statements = value.statements.map(s))
      case value: ScalaParameter[Parsed] => value.copy(default = value.default.map(e))
      case value: ScalaParent[Parsed] => value.copy(arguments = value.arguments.map(e))
      case value: ScalaGenerator[Parsed] => value.copy(collection = e(value.collection), guards = value.guards.map(e))
      case value: ScalaCatch[Parsed] => value.copy(body = part(value.body))
      case value@(_: ScalaComment[Parsed] | _: ScalaUnparsable[Parsed] | _: ScalaImport[Parsed] | _: ScalaPackage[Parsed] | _: ScalaOtherStatement[?]) => value
      case value: ScalaVariableDef[Parsed] => value.copy(value = value.value.map(e))
      case value: ScalaFunctionDef[Parsed] => value.copy(lists = value.lists.map(_.map(part(_))), body = value.body.map(part(_)))
      case value: ScalaClassDef[Parsed] => value.copy(lists = value.lists.map(_.map(part(_))), parents = value.parents.map(part(_)), members = value.members.map(s))
      case value: ScalaReturn[Parsed] => value.copy(value = value.value.map(e))
      case value: ScalaThrow[Parsed] => value.copy(error = e(value.error))
      case value: ScalaBlockStatement[Parsed] => value.copy(body = part(value.body))
      case value: ScalaIf[Parsed] => value.copy(condition = e(value.condition), thenBlock = part(value.thenBlock), elseBlock = value.elseBlock.map(part(_)))
      case value: ScalaWhile[Parsed] => value.copy(condition = e(value.condition), body = part(value.body))
      case value: ScalaFor[Parsed] => value.copy(generators = value.generators.map(part(_)), body = part(value.body))
      case value: ScalaTry[Parsed] => value.copy(body = part(value.body), catches = value.catches.map(part(_)), finallyBlock = value.finallyBlock.map(part(_)))
      case value: ScalaAssignment[Parsed] => value.copy(target = e(value.target), value = e(value.value))
      case value: ScalaCompoundAssignment[Parsed] => value.copy(target = e(value.target), value = e(value.value))
      case value: ScalaExpressionStatement[Parsed] => value.copy(expression = e(value.expression))
      case value@(_: ScalaLiteral[Parsed] | _: ScalaName[Parsed] | _: ScalaThis[Parsed] | _: ScalaSuper[Parsed] | _: ScalaOtherExpression[?]) => value
      case value: ScalaInterpolated => value.copy(parts = value.parts.map(_.map(e)))
      case value: ScalaMember[Parsed] => value.copy(receiver = e(value.receiver))
      case value: ScalaCall[Parsed] => value.copy(receiver = value.receiver.map(e), arguments = value.arguments.map(e))
      case value: ScalaApply[Parsed] => value.copy(receiver = e(value.receiver), arguments = value.arguments.map(e))
      case value: ScalaNew[Parsed] => value.copy(arguments = value.arguments.map(e))
      case value: ScalaNamedArgument[Parsed] => value.copy(value = e(value.value))
      case value: ScalaBinary[Parsed] => value.copy(left = e(value.left), right = e(value.right))
      case value: ScalaInfix => value.copy(left = e(value.left), right = e(value.right))
      case value: ScalaUnary[Parsed] => value.copy(operand = e(value.operand))
      case value: ScalaParenthesized[Parsed] => value.copy(expression = e(value.expression))
      case value: ScalaStatementValue[Parsed] => value.copy(statement = s(value.statement))
    }
    mapped.asInstanceOf[ScalaAstElement[Q]]
  }
}

/** A phase change of a Scala tree, `P` to `Q`, like [[it.evadid.vm.conversion.javacode.JavaPhaseChange]]: a rewrite
  * handles the nodes it changes and those the target phase drops itself, and carries every other node over.
  */
private[conversion] trait ScalaPhaseChange[P, Q] {
  def statement(value: ScalaStatement[P]): ScalaStatement[Q]

  def expression(value: ScalaExpression[P]): ScalaExpression[Q]

  /** Any other child: a block, a parameter, a generator, … */
  def part(value: ScalaAstElement[P]): ScalaAstElement[Q] = ScalaAstRewrite.structure(value, this)

  /** `node`, which every phase holds, in `Q` with its children changed. */
  final def carried[T[X] <: ScalaInEveryPhase[X]](node: T[P]): T[Q] = ScalaAstRewrite.structure(node, this).asInstanceOf[T[Q]]

  final def carriedStatement(node: ScalaStatement[P] & ScalaInEveryPhase[P]): ScalaStatement[Q] =
    ScalaAstRewrite.structure(node, this).asInstanceOf[ScalaStatement[Q]]

  final def carriedExpression(node: ScalaExpression[P] & ScalaInEveryPhase[P]): ScalaExpression[Q] =
    ScalaAstRewrite.structure(node, this).asInstanceOf[ScalaExpression[Q]]

  /** `node`, held only up to Normalized, in `Q`, which holds such nodes too, with its children changed. */
  final def carriedStatement(node: ScalaStatement[P] & ScalaUpToNormalizedNode[?])(using Q <:< UpToNormalized): ScalaStatement[Q] =
    ScalaAstRewrite.structure(node, this).asInstanceOf[ScalaStatement[Q]]

  final def carriedExpression(node: ScalaExpression[P] & ScalaUpToNormalizedNode[?])(using Q <:< UpToNormalized): ScalaExpression[Q] =
    ScalaAstRewrite.structure(node, this).asInstanceOf[ScalaExpression[Q]]
}
