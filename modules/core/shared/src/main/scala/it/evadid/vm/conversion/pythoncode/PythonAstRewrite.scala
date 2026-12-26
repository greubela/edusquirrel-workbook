package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.layer.UpToNormalized

/** Rewrites a Python tree of one phase bottom-up: every node's children are rewritten before the node itself. The
  * rewrite must keep a node's category (a statement stays a statement, an expression an expression, a block a block) and
  * its phase; rewrites that change the phase are [[it.evadid.vm.conversion.layer.PhaseRewrite]]s, which carry the nodes
  * they keep over with a [[PythonPhaseChange]].
  */
private[conversion] object PythonAstRewrite {
  def apply[P, T <: PythonAstElement[P]](node: T)(rewrite: PartialFunction[PythonAstElement[P], PythonAstElement[P]]): T = {
    def go[A <: PythonAstElement[P]](value: A): A = rewrite.applyOrElse(children(value, go), identity).asInstanceOf[A]

    go(node)
  }

  /** `node` with each child replaced by `rewritten(that child)`. */
  def children[P](node: PythonAstElement[P], rewritten: PythonAstElement[P] => PythonAstElement[P]): PythonAstElement[P] = node match {
    case _: PythonUnsupportedStatement | _: PythonUnsupportedExpression => node
    case _ => structure(node, new PythonPhaseChange[P, P] {
      override def statement(value: PythonStatement[P]): PythonStatement[P] = rewritten(value).asInstanceOf[PythonStatement[P]]

      override def expression(value: PythonExpression[P]): PythonExpression[P] = rewritten(value).asInstanceOf[PythonExpression[P]]

      override def part(value: PythonAstElement[P]): PythonAstElement[P] = rewritten(value)
    })
  }

  /** `node` with each child replaced through `change`, in `change`'s target phase. The phases are phantom types, so one
    * structural map, written for Parsed, serves every phase; the typed entries of [[PythonPhaseChange]] guard which node
    * may reach which phase. The unsupported nodes, which Parsed does not hold, are left to [[children]].
    */
  private[pythoncode] def structure[P, Q](node: PythonAstElement[P], change: PythonPhaseChange[P, Q]): PythonAstElement[Q] = {
    val parsed = change.asInstanceOf[PythonPhaseChange[Parsed, Parsed]]

    def part[A <: PythonAstElement[Parsed]](value: A): A = parsed.part(value).asInstanceOf[A]

    def e(value: PythonExpression[Parsed]): PythonExpression[Parsed] = parsed.expression(value)

    def s(value: PythonStatement[Parsed]): PythonStatement[Parsed] = parsed.statement(value)

    def b(value: PythonBlock[Parsed]): PythonBlock[Parsed] = part(value)

    val mapped: PythonAstElement[Parsed] = node.asInstanceOf[PythonAstElement[Parsed]] match {
      case value: PythonModule[Parsed] => value.copy(statements = value.statements.map(s))
      case value: PythonBlock[Parsed] => value.copy(statements = value.statements.map(s))
      case value: PythonParameter[Parsed] => value.copy(default = value.default.map(e))
      case value: PythonExceptHandler[Parsed] => value.copy(exception = value.exception.map(e), body = b(value.body))
      case value@(_: PythonComment[Parsed] | _: PythonUnparsable[Parsed] | _: PythonPass[Parsed] | _: PythonBreak[?] | _: PythonContinue[?] |
                  _: PythonGlobal[Parsed] | _: PythonImport[Parsed] | _: PythonImportFrom[Parsed] | _: PythonNonlocal[?]) => value
      case value: PythonWith[Parsed] => value.copy(items = value.items.map(part(_)), body = b(value.body))
      case value: PythonWithItem[Parsed] => value.copy(context = e(value.context), target = value.target.map(e))
      case value: PythonMatch[Parsed] => value.copy(subject = e(value.subject), cases = value.cases.map(part(_)))
      case value: PythonMatchCase[Parsed] => value.copy(pattern = e(value.pattern), guard = value.guard.map(e), body = b(value.body))
      case value: PythonAssert[Parsed] => value.copy(condition = e(value.condition), message = value.message.map(e))
      case value: PythonTypeAlias[Parsed] => value.copy(value = e(value.value))
      case value: PythonChainedAssignment[Parsed] => value.copy(targets = value.targets.map(e), value = e(value.value))
      case value: PythonRaise[Parsed] => value.copy(value = value.value.map(e), cause = value.cause.map(e))
      case value: PythonReturn[Parsed] => value.copy(value = value.value.map(e))
      case value: PythonDelete[Parsed] => value.copy(target = e(value.target))
      case value: PythonIf[Parsed] => value.copy(condition = e(value.condition), thenBlock = b(value.thenBlock), elseBlock = value.elseBlock.map(b))
      case value: PythonWhile[Parsed] => value.copy(condition = e(value.condition), body = b(value.body), elseBlock = value.elseBlock.map(b))
      case value: PythonFor[Parsed] => value.copy(target = e(value.target), iterable = e(value.iterable), body = b(value.body), elseBlock = value.elseBlock.map(b))
      case value: PythonTry[Parsed] => value.copy(body = b(value.body), handlers = value.handlers.map(part(_)), elseBlock = value.elseBlock.map(b),
        finallyBlock = value.finallyBlock.map(b))
      case value: PythonFunctionDef[Parsed] => value.copy(parameters = value.parameters.map(part(_)), body = b(value.body))
      case value: PythonClassDef[Parsed] => value.copy(bases = value.bases.map(e), body = b(value.body))
      case value: PythonAssignment[Parsed] => value.copy(target = e(value.target), value = value.value.map(e))
      case value: PythonAugmentedAssignment => value.copy(target = e(value.target), value = e(value.value))
      case value: PythonExpressionStatement[Parsed] => value.copy(expression = e(value.expression))
      case value@(_: PythonLiteral[Parsed] | _: PythonName[Parsed] | _: PythonAdjacentStrings[?]) => value
      case value: PythonStarred[Parsed] => value.copy(value = e(value.value))
      case value: PythonConditional[Parsed] => value.copy(condition = e(value.condition), whenTrue = e(value.whenTrue), whenFalse = e(value.whenFalse))
      case value: PythonComprehension[Parsed] => value.copy(element = e(value.element), value = value.value.map(e), clauses = value.clauses.map(part(_)))
      case value: PythonComprehensionClause[Parsed] => value.copy(target = e(value.target), iterable = e(value.iterable), conditions = value.conditions.map(e))
      case value: PythonLambda[Parsed] => value.copy(parameters = value.parameters.map(part(_)), body = e(value.body))
      case value: PythonAwait[Parsed] => value.copy(value = e(value.value))
      case value: PythonYield[Parsed] => value.copy(value = value.value.map(e))
      case value: PythonSlice[Parsed] => value.copy(lower = value.lower.map(e), upper = value.upper.map(e), step = value.step.map(e))
      case value: PythonList[Parsed] => value.copy(items = value.items.map(e))
      case value: PythonTuple[Parsed] => value.copy(items = value.items.map(e))
      case value: PythonParenthesized[Parsed] => value.copy(expression = e(value.expression))
      case value: PythonSet[Parsed] => value.copy(items = value.items.map(e))
      case value: PythonDict[Parsed] => value.copy(entries = value.entries.map((key, item) => (e(key), e(item))), unpacked = value.unpacked.map(e))
      case value: PythonAttribute[Parsed] => value.copy(receiver = e(value.receiver))
      case value: PythonSubscript[Parsed] => value.copy(receiver = e(value.receiver), indices = value.indices.map(e))
      case value: PythonCall[Parsed] => value.copy(callee = e(value.callee), arguments = value.arguments.map(e))
      case value: PythonKeywordArgument[Parsed] => value.copy(value = e(value.value))
      case value: PythonNamedExpression[Parsed] => value.copy(value = e(value.value))
      case value: PythonBinary[Parsed] => value.copy(left = e(value.left), right = e(value.right))
      case value: PythonComparison => value.copy(first = e(value.first), comparisons = value.comparisons.map((operator, right) => (operator, e(right))))
      case value: PythonFormattedText => value.copy(parts = value.parts.map(_.map(e)))
      case value: PythonUnary[Parsed] => value.copy(operand = e(value.operand))
    }
    mapped.asInstanceOf[PythonAstElement[Q]]
  }
}

/** A phase change of a Python tree, `P` to `Q`: what it does with each kind of child. A rewrite handles the nodes it
  * changes and those the target phase drops itself, and carries every other node over with [[carriedStatement]],
  * [[carriedExpression]] or [[carried]]; the compiler checks that its matches cover every node of `P`.
  */
private[conversion] trait PythonPhaseChange[P, Q] {
  def statement(value: PythonStatement[P]): PythonStatement[Q]

  def expression(value: PythonExpression[P]): PythonExpression[Q]

  /** Any other child: a block, parameter, except handler, `with` item, `match` case or comprehension clause. */
  def part(value: PythonAstElement[P]): PythonAstElement[Q] = PythonAstRewrite.structure(value, this)

  /** `node`, which every phase holds, in `Q` with its children changed. */
  final def carried[T[X] <: PythonInEveryPhase[X]](node: T[P]): T[Q] = PythonAstRewrite.structure(node, this).asInstanceOf[T[Q]]

  final def carriedStatement(node: PythonStatement[P] & PythonInEveryPhase[P]): PythonStatement[Q] =
    PythonAstRewrite.structure(node, this).asInstanceOf[PythonStatement[Q]]

  final def carriedExpression(node: PythonExpression[P] & PythonInEveryPhase[P]): PythonExpression[Q] =
    PythonAstRewrite.structure(node, this).asInstanceOf[PythonExpression[Q]]

  /** `node`, a construct without a shared form, in `Q`, which holds such constructs too, with its children changed. */
  final def carriedStatement(node: PythonStatement[P] & PythonUpToNormalizedNode[?])(using Q <:< UpToNormalized): PythonStatement[Q] =
    PythonAstRewrite.structure(node, this).asInstanceOf[PythonStatement[Q]]

  final def carriedExpression(node: PythonExpression[P] & PythonUpToNormalizedNode[?])(using Q <:< UpToNormalized): PythonExpression[Q] =
    PythonAstRewrite.structure(node, this).asInstanceOf[PythonExpression[Q]]
}
