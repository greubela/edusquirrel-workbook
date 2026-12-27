package it.evadid.vm.conversion.arduinocode

import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.layer.UpToNormalized

/** Rewrites an Arduino C tree of one phase bottom-up, as [[it.evadid.vm.conversion.javacode.JavaAstRewrite]] does Java's:
  * every node's children are rewritten before the node itself, keeping its category and phase.
  */
private[conversion] object ArduinoAstRewrite {
  def apply[P, T <: ArduinoAstElement[P]](node: T)(rewrite: PartialFunction[ArduinoAstElement[P], ArduinoAstElement[P]]): T = {
    def go[A <: ArduinoAstElement[P]](value: A): A = rewrite.applyOrElse(children(value, go), identity).asInstanceOf[A]

    go(node)
  }

  /** `node` with each child replaced by `rewritten(that child)`. */
  def children[P](node: ArduinoAstElement[P], rewritten: ArduinoAstElement[P] => ArduinoAstElement[P]): ArduinoAstElement[P] = node match {
    case _: ArduinoUnsupportedStatement | _: ArduinoUnsupportedExpression => node
    case _ => structure(node, new ArduinoPhaseChange[P, P] {
      override def statement(value: ArduinoStatement[P]): ArduinoStatement[P] = rewritten(value).asInstanceOf[ArduinoStatement[P]]

      override def expression(value: ArduinoExpression[P]): ArduinoExpression[P] = rewritten(value).asInstanceOf[ArduinoExpression[P]]

      override def variable(value: ArduinoVariableDeclaration[P]): ArduinoVariableDeclaration[P] = rewritten(value).asInstanceOf[ArduinoVariableDeclaration[P]]

      override def part(value: ArduinoAstElement[P]): ArduinoAstElement[P] = rewritten(value)
    })
  }

  /** `node` with each child replaced through `change`, in `change`'s target phase. The phases are phantom types, so one
    * structural map, written for Parsed, serves every phase; the typed entries of [[ArduinoPhaseChange]] guard which node
    * may reach which phase. The unsupported nodes, which Parsed does not hold, are left to [[children]].
    */
  private[arduinocode] def structure[P, Q](node: ArduinoAstElement[P], change: ArduinoPhaseChange[P, Q]): ArduinoAstElement[Q] = {
    val parsed = change.asInstanceOf[ArduinoPhaseChange[Parsed, Parsed]]

    def part[A <: ArduinoAstElement[Parsed]](value: A): A = parsed.part(value).asInstanceOf[A]

    def e(value: ArduinoExpression[Parsed]): ArduinoExpression[Parsed] = parsed.expression(value)

    def s(value: ArduinoStatement[Parsed]): ArduinoStatement[Parsed] = parsed.statement(value)

    def b(value: ArduinoBlock[Parsed]): ArduinoBlock[Parsed] = part(value)

    def v(value: ArduinoVariableDeclaration[Parsed]): ArduinoVariableDeclaration[Parsed] = parsed.variable(value)

    val mapped: ArduinoAstElement[Parsed] = node.asInstanceOf[ArduinoAstElement[Parsed]] match {
      case value: ArduinoSketch[Parsed] => value.copy(statements = value.statements.map(s))
      case value: ArduinoBlock[Parsed] => value.copy(statements = value.statements.map(s))
      case value: ArduinoSwitchCase[Parsed] => value.copy(label = value.label.map(e), body = b(value.body))
      case value@(_: ArduinoComment[Parsed] | _: ArduinoUnparsable[Parsed] | _: ArduinoEmptyStatement[Parsed] | _: ArduinoInclude[Parsed] |
                  _: ArduinoDirective[?] | _: ArduinoBreak[?] | _: ArduinoContinue[?]) => value
      case value: ArduinoBlockStatement[Parsed] => value.copy(body = b(value.body))
      case value: ArduinoVariableDeclarations => value.copy(declarations = value.declarations.map(v))
      case value: ArduinoVariableDeclaration[Parsed] => value.copy(value = value.value.map(e))
      case value: ArduinoReturn[Parsed] => value.copy(value = value.value.map(e))
      case value: ArduinoIf[Parsed] => value.copy(condition = e(value.condition), thenBlock = b(value.thenBlock), elseBlock = value.elseBlock.map(b))
      case value: ArduinoWhile[Parsed] => value.copy(condition = e(value.condition), body = b(value.body))
      case value: ArduinoDoWhile[Parsed] => value.copy(body = b(value.body), condition = e(value.condition))
      case value: ArduinoFor[Parsed] => value.copy(init = value.init.map(s), condition = value.condition.map(e), update = value.update.map(e), body = b(value.body))
      case value: ArduinoSwitch[Parsed] => value.copy(selector = e(value.selector), cases = value.cases.map(part(_)))
      case value: ArduinoStructDef[Parsed] => value.copy(fields = value.fields.map(v))
      case value: ArduinoFunctionDef[Parsed] => value.copy(parameters = value.parameters.map(v), body = value.body.map(b))
      case value: ArduinoAssignment[Parsed] => value.copy(target = e(value.target), value = e(value.value))
      case value: ArduinoCompoundAssignment => value.copy(target = e(value.target), value = e(value.value))
      case value: ArduinoExpressionStatement[Parsed] => value.copy(expression = e(value.expression))
      case value@(_: ArduinoLiteral[Parsed] | _: ArduinoName[Parsed] | _: ArduinoSizeof[?]) => value
      case value: ArduinoMember[Parsed] => value.copy(receiver = e(value.receiver))
      case value: ArduinoCall[Parsed] => value.copy(receiver = value.receiver.map(e), arguments = value.arguments.map(e))
      case value: ArduinoSubscript[Parsed] => value.copy(receiver = e(value.receiver), index = e(value.index))
      case value: ArduinoInitializer[Parsed] => value.copy(values = value.values.map(e))
      case value: ArduinoAssignmentExpression[Parsed] => value.copy(target = e(value.target), value = e(value.value))
      case value: ArduinoCompoundAssignmentExpression => value.copy(target = e(value.target), value = e(value.value))
      case value: ArduinoAddressOf[Parsed] => value.copy(operand = e(value.operand))
      case value: ArduinoDereference[Parsed] => value.copy(operand = e(value.operand))
      case value: ArduinoConditional[Parsed] => value.copy(condition = e(value.condition), whenTrue = e(value.whenTrue), whenFalse = e(value.whenFalse))
      case value: ArduinoBinary[Parsed] => value.copy(left = e(value.left), right = e(value.right))
      case value: ArduinoUnary[Parsed] => value.copy(operand = e(value.operand))
      case value: ArduinoUpdate[Parsed] => value.copy(operand = e(value.operand))
      case value: ArduinoCast[Parsed] => value.copy(operand = e(value.operand))
      case value: ArduinoParenthesized[Parsed] => value.copy(expression = e(value.expression))
    }
    mapped.asInstanceOf[ArduinoAstElement[Q]]
  }
}

/** A phase change of an Arduino C tree, `P` to `Q`, like [[it.evadid.vm.conversion.javacode.JavaPhaseChange]]: a rewrite
  * handles the nodes it changes and those the target phase drops itself, and carries every other node over.
  */
private[conversion] trait ArduinoPhaseChange[P, Q] {
  def statement(value: ArduinoStatement[P]): ArduinoStatement[Q]

  def expression(value: ArduinoExpression[P]): ArduinoExpression[Q]

  /** A declaration in a typed place: a parameter or a struct's field. */
  def variable(value: ArduinoVariableDeclaration[P]): ArduinoVariableDeclaration[Q] = carried(value)

  /** Any other child: a block or a switch case. */
  def part(value: ArduinoAstElement[P]): ArduinoAstElement[Q] = ArduinoAstRewrite.structure(value, this)

  /** `node`, which every phase holds, in `Q` with its children changed. */
  final def carried[T[X] <: ArduinoInEveryPhase[X]](node: T[P]): T[Q] = ArduinoAstRewrite.structure(node, this).asInstanceOf[T[Q]]

  final def carriedStatement(node: ArduinoStatement[P] & ArduinoInEveryPhase[P]): ArduinoStatement[Q] =
    ArduinoAstRewrite.structure(node, this).asInstanceOf[ArduinoStatement[Q]]

  final def carriedExpression(node: ArduinoExpression[P] & ArduinoInEveryPhase[P]): ArduinoExpression[Q] =
    ArduinoAstRewrite.structure(node, this).asInstanceOf[ArduinoExpression[Q]]

  /** `node`, held only up to Normalized, in `Q`, which holds such nodes too, with its children changed. */
  final def carriedStatement(node: ArduinoStatement[P] & ArduinoUpToNormalizedNode[?])(using Q <:< UpToNormalized): ArduinoStatement[Q] =
    ArduinoAstRewrite.structure(node, this).asInstanceOf[ArduinoStatement[Q]]

  final def carriedExpression(node: ArduinoExpression[P] & ArduinoUpToNormalizedNode[?])(using Q <:< UpToNormalized): ArduinoExpression[Q] =
    ArduinoAstRewrite.structure(node, this).asInstanceOf[ArduinoExpression[Q]]
}
