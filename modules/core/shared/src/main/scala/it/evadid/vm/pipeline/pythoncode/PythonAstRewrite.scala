package it.evadid.vm.pipeline.pythoncode

/** Rewrites Python trees bottom-up: every node's children are rewritten before the node itself. The rewrite must keep a
  * node's category (a statement stays a statement, an expression an expression, a block a block).
  */
object PythonAstRewrite {
  def apply[T <: PythonAstElement](node: T)(rewrite: PartialFunction[PythonAstElement, PythonAstElement]): T = {
    def go[A <: PythonAstElement](value: A): A = rewrite.applyOrElse(children(value, go), identity).asInstanceOf[A]
    go(node)
  }

  /** `node` with each child replaced by `rewritten(that child)`. */
  private def children(node: PythonAstElement, rewritten: PythonAstElement => PythonAstElement): PythonAstElement = {
    def child[A <: PythonAstElement](value: A): A = rewritten(value).asInstanceOf[A]
    def e(value: PythonExpression): PythonExpression = child(value)
    def s(value: PythonStatement): PythonStatement = child(value)
    def b(value: PythonBlock): PythonBlock = child(value)
    node match {
      case value: PythonModule => value.copy(statements = value.statements.map(s))
      case value: PythonBlock => value.copy(statements = value.statements.map(s))
      case value: PythonParameter => value.copy(default = value.default.map(e))
      case value: PythonExceptHandler => value.copy(exception = value.exception.map(e), body = b(value.body))
      case _: PythonComment | _: PythonUnparsable | _: PythonUnsupportedStatement | _: PythonPass | _: PythonBreak | _: PythonContinue |
           _: PythonGlobal | _: PythonImport | _: PythonImportFrom => node
      case value: PythonRaise => value.copy(value = value.value.map(e), cause = value.cause.map(e))
      case value: PythonReturn => value.copy(value = value.value.map(e))
      case value: PythonDelete => value.copy(target = e(value.target))
      case value: PythonIf => value.copy(condition = e(value.condition), thenBlock = b(value.thenBlock), elseBlock = value.elseBlock.map(b))
      case value: PythonWhile => value.copy(condition = e(value.condition), body = b(value.body), elseBlock = value.elseBlock.map(b))
      case value: PythonFor => value.copy(target = e(value.target), iterable = e(value.iterable), body = b(value.body), elseBlock = value.elseBlock.map(b))
      case value: PythonTry => value.copy(body = b(value.body), handlers = value.handlers.map(child(_)), elseBlock = value.elseBlock.map(b),
        finallyBlock = value.finallyBlock.map(b))
      case value: PythonFunctionDef => value.copy(parameters = value.parameters.map(child(_)), body = b(value.body))
      case value: PythonClassDef => value.copy(bases = value.bases.map(e), body = b(value.body))
      case value: PythonAssignment => value.copy(target = e(value.target), value = value.value.map(e))
      case value: PythonAugmentedAssignment => value.copy(target = e(value.target), value = e(value.value))
      case value: PythonExpressionStatement => value.copy(expression = e(value.expression))
      case _: PythonUnsupportedExpression | _: PythonLiteral | _: PythonName => node
      case value: PythonList => value.copy(items = value.items.map(e))
      case value: PythonTuple => value.copy(items = value.items.map(e))
      case value: PythonSet => value.copy(items = value.items.map(e))
      case value: PythonDict => value.copy(entries = value.entries.map((key, item) => (e(key), e(item))))
      case value: PythonAttribute => value.copy(receiver = e(value.receiver))
      case value: PythonSubscript => value.copy(receiver = e(value.receiver), indices = value.indices.map(e))
      case value: PythonCall => value.copy(callee = e(value.callee), arguments = value.arguments.map(e))
      case value: PythonKeywordArgument => value.copy(value = e(value.value))
      case value: PythonNamedExpression => value.copy(value = e(value.value))
      case value: PythonBinary => value.copy(left = e(value.left), right = e(value.right))
      case value: PythonComparison => value.copy(first = e(value.first), comparisons = value.comparisons.map((operator, right) => (operator, e(right))))
      case value: PythonUnary => value.copy(operand = e(value.operand))
    }
  }
}
