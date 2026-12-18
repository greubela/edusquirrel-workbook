package it.evadid.vm.conversion.pythoncode

/** Rewrites a Python tree of one phase bottom-up: every node's children are rewritten before the node itself. The
  * rewrite must keep a node's category (a statement stays a statement, an expression an expression, a block a block) and
  * its phase; rewrites that change the phase are [[it.evadid.vm.conversion.layer.PhaseRewrite]]s.
  */
private[conversion] object PythonAstRewrite {
  def apply[P, T <: PythonAstElement[P]](node: T)(rewrite: PartialFunction[PythonAstElement[P], PythonAstElement[P]]): T = {
    def go[A <: PythonAstElement[P]](value: A): A = rewrite.applyOrElse(children(value, go), identity).asInstanceOf[A]

    go(node)
  }

  /** `node` with each child replaced by `rewritten(that child)`. */
  def children[P](node: PythonAstElement[P], rewritten: PythonAstElement[P] => PythonAstElement[P]): PythonAstElement[P] = {
    def child[A <: PythonAstElement[P]](value: A): A = rewritten(value).asInstanceOf[A]

    def e(value: PythonExpression[P]): PythonExpression[P] = child(value)

    def s(value: PythonStatement[P]): PythonStatement[P] = child(value)

    def b(value: PythonBlock[P]): PythonBlock[P] = child(value)

    node match {
      case value: PythonModule[P] => value.copy(statements = value.statements.map(s))
      case value: PythonBlock[P] => value.copy(statements = value.statements.map(s))
      case value: PythonParameter[P] => value.copy(default = value.default.map(e))
      case value: PythonExceptHandler[p] => value.copy(exception = value.exception.map(e), body = b(value.body))
      case _: PythonComment[P] | _: PythonUnparsable[P] | _: PythonUnsupportedStatement | _: PythonPass[P] | _: PythonBreak[?] | _: PythonContinue[?] |
           _: PythonGlobal[P] | _: PythonImport[P] | _: PythonImportFrom[P] | _: PythonNonlocal[?] => node
      case value: PythonWith[p] => value.copy(items = value.items.map(child(_)), body = b(value.body))
      case value: PythonWithItem[p] => value.copy(context = e(value.context), target = value.target.map(e))
      case value: PythonMatch[p] => value.copy(subject = e(value.subject), cases = value.cases.map(child(_)))
      case value: PythonMatchCase[p] => value.copy(pattern = e(value.pattern), guard = value.guard.map(e), body = b(value.body))
      case value: PythonAssert[p] => value.copy(condition = e(value.condition), message = value.message.map(e))
      case value: PythonTypeAlias[p] => value.copy(value = e(value.value))
      case value: PythonChainedAssignment[p] => value.copy(targets = value.targets.map(e), value = e(value.value))
      case value: PythonRaise[p] => value.copy(value = value.value.map(e), cause = value.cause.map(e))
      case value: PythonReturn[P] => value.copy(value = value.value.map(e))
      case value: PythonDelete[P] => value.copy(target = e(value.target))
      case value: PythonIf[P] => value.copy(condition = e(value.condition), thenBlock = b(value.thenBlock), elseBlock = value.elseBlock.map(b))
      case value: PythonWhile[P] => value.copy(condition = e(value.condition), body = b(value.body), elseBlock = value.elseBlock.map(b))
      case value: PythonFor[P] => value.copy(target = e(value.target), iterable = e(value.iterable), body = b(value.body), elseBlock = value.elseBlock.map(b))
      case value: PythonTry[p] => value.copy(body = b(value.body), handlers = value.handlers.map(child(_)), elseBlock = value.elseBlock.map(b),
        finallyBlock = value.finallyBlock.map(b))
      case value: PythonFunctionDef[P] => value.copy(parameters = value.parameters.map(child(_)), body = b(value.body))
      case value: PythonClassDef[P] => value.copy(bases = value.bases.map(e), body = b(value.body))
      case value: PythonAssignment[P] => value.copy(target = e(value.target), value = value.value.map(e))
      case value: PythonAugmentedAssignment => value.copy(target = e(value.target), value = e(value.value))
      case value: PythonExpressionStatement[P] => value.copy(expression = e(value.expression))
      case _: PythonUnsupportedExpression | _: PythonLiteral[P] | _: PythonName[P] | _: PythonAdjacentStrings[?] => node
      case value: PythonStarred[p] => value.copy(value = e(value.value))
      case value: PythonConditional[p] => value.copy(condition = e(value.condition), whenTrue = e(value.whenTrue), whenFalse = e(value.whenFalse))
      case value: PythonComprehension[p] => value.copy(element = e(value.element), value = value.value.map(e), clauses = value.clauses.map(child(_)))
      case value: PythonComprehensionClause[p] => value.copy(target = e(value.target), iterable = e(value.iterable), conditions = value.conditions.map(e))
      case value: PythonLambda[p] => value.copy(parameters = value.parameters.map(child(_)), body = e(value.body))
      case value: PythonAwait[p] => value.copy(value = e(value.value))
      case value: PythonYield[p] => value.copy(value = value.value.map(e))
      case value: PythonSlice[p] => value.copy(lower = value.lower.map(e), upper = value.upper.map(e), step = value.step.map(e))
      case value: PythonList[P] => value.copy(items = value.items.map(e))
      case value: PythonTuple[P] => value.copy(items = value.items.map(e))
      case value: PythonParenthesized[p] => value.copy(expression = e(value.expression))
      case value: PythonSet[P] => value.copy(items = value.items.map(e))
      case value: PythonDict[P] => value.copy(entries = value.entries.map((key, item) => (e(key), e(item))), unpacked = value.unpacked.map(child(_)))
      case value: PythonAttribute[P] => value.copy(receiver = e(value.receiver))
      case value: PythonSubscript[P] => value.copy(receiver = e(value.receiver), indices = value.indices.map(e))
      case value: PythonCall[P] => value.copy(callee = e(value.callee), arguments = value.arguments.map(e))
      case value: PythonKeywordArgument[P] => value.copy(value = e(value.value))
      case value: PythonNamedExpression[p] => value.copy(value = e(value.value))
      case value: PythonBinary[P] => value.copy(left = e(value.left), right = e(value.right))
      case value: PythonComparison => value.copy(first = e(value.first), comparisons = value.comparisons.map((operator, right) => (operator, e(right))))
      case value: PythonFormattedText => value.copy(parts = value.parts.map(_.map(e)))
      case value: PythonUnary[P] => value.copy(operand = e(value.operand))
    }
  }
}
