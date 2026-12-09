package it.evadid.vm.conversion.javacode

/** Rewrites a Java tree of one phase bottom-up: every node's children are rewritten before the node itself. The rewrite
  * must keep a node's category (a statement stays a statement, an expression an expression, a block a block) and its
  * phase; rewrites that change the phase are [[it.evadid.vm.conversion.layer.PhaseRewrite]]s.
  */
private[conversion] object JavaAstRewrite {
  def apply[P, T <: JavaAstElement[P]](node: T)(rewrite: PartialFunction[JavaAstElement[P], JavaAstElement[P]]): T = {
    def go[A <: JavaAstElement[P]](value: A): A = rewrite.applyOrElse(children(value, go), identity).asInstanceOf[A]
    go(node)
  }

  /** Expressions only, e.g. renaming every `Main.x` to `x`. */
  def expressions[P, T <: JavaAstElement[P]](node: T)(rewrite: PartialFunction[JavaExpression[P], JavaExpression[P]]): T =
    apply[P, T](node) { case expression: JavaExpression[P] @unchecked if rewrite.isDefinedAt(expression) => rewrite(expression) }

  /** `node` with each child replaced by `rewritten(that child)`. */
  private def children[P](node: JavaAstElement[P], rewritten: JavaAstElement[P] => JavaAstElement[P]): JavaAstElement[P] = {
    def child[A <: JavaAstElement[P]](value: A): A = rewritten(value).asInstanceOf[A]
    def e(value: JavaExpression[P]): JavaExpression[P] = child(value)
    def s(value: JavaStatement[P]): JavaStatement[P] = child(value)
    def b(value: JavaBlock[P]): JavaBlock[P] = child(value)
    def v(value: JavaVariableDeclaration[P]): JavaVariableDeclaration[P] = child(value)
    node match {
      case value: JavaCompilationUnit[P] => value.copy(statements = value.statements.map(s))
      case value: JavaBlock[P] => value.copy(statements = value.statements.map(s))
      case value: JavaSwitchCase[p] => value.copy(labels = value.labels.map(e), body = b(value.body))
      case value: JavaCatchClause[p] => value.copy(parameter = v(value.parameter), body = b(value.body))
      case value: JavaAnnotation[P] => value.copy(arguments = value.arguments.map(e))
      case value: JavaEnumConstant[P] => value.copy(arguments = value.arguments.map(e), body = value.body.map(b), annotations = value.annotations.map(child(_)))
      case _: JavaComment[P] | _: JavaUnparsable[P] | _: JavaUnsupportedStatement | _: JavaEmptyStatement[P] | _: JavaPackage[P] | _: JavaImport[P] |
           _: JavaBreak[?] | _: JavaContinue[?] => node
      case value: JavaLabeled[p] => value.copy(statement = s(value.statement))
      case value: JavaAssert[p] => value.copy(condition = e(value.condition), message = value.message.map(e))
      case value: JavaSynchronized[p] => value.copy(lock = e(value.lock), body = b(value.body))
      case value: JavaBlockStatement[p] => value.copy(body = b(value.body))
      case value: JavaVariableDeclarations[p] => value.copy(declarations = value.declarations.map(v))
      case value: JavaReturn[P] => value.copy(value = value.value.map(e))
      case value: JavaThrow[p] => value.copy(value = e(value.value))
      case value: JavaYield[p] => value.copy(value = e(value.value))
      case value: JavaIf[P] => value.copy(condition = e(value.condition), thenBlock = b(value.thenBlock), elseBlock = value.elseBlock.map(b))
      case value: JavaWhile[P] => value.copy(condition = e(value.condition), body = b(value.body))
      case value: JavaDoWhile[p] => value.copy(body = b(value.body), condition = e(value.condition))
      case value: JavaFor[P] => value.copy(init = value.init.map(s), condition = value.condition.map(e), update = value.update.map(e), body = b(value.body))
      case value: JavaForEach[P] => value.copy(variable = v(value.variable), iterable = e(value.iterable), body = b(value.body))
      case value: JavaSwitch[p] => value.copy(selector = e(value.selector), cases = value.cases.map(child(_)))
      case value: JavaTry[p] => value.copy(body = b(value.body), catches = value.catches.map(child(_)), finallyBlock = value.finallyBlock.map(b),
        resources = value.resources.map(s))
      case value: JavaClassDef[P] => value.copy(body = b(value.body), components = value.components.map(v), constants = value.constants.map(child(_)),
        annotations = value.annotations.map(child(_)))
      case value: JavaMethodDef[P] => value.copy(parameters = value.parameters.map(v), body = value.body.map(b), defaultValue = value.defaultValue.map(e),
        annotations = value.annotations.map(child(_)))
      case value: JavaVariableDeclaration[P] => value.copy(value = value.value.map(e), annotations = value.annotations.map(child(_)))
      case value: JavaAssignment[P] => value.copy(target = e(value.target), value = e(value.value))
      case value: JavaCompoundAssignment => value.copy(target = e(value.target), value = e(value.value))
      case value: JavaExpressionStatement[P] => value.copy(expression = e(value.expression))
      case _: JavaUnsupportedExpression | _: JavaLiteral[P] | _: JavaName[P] | _: JavaThis[P] | _: JavaSuper[?] | _: JavaClassLiteral[?] |
           _: JavaQualifiedThis[?] | _: JavaTypePattern[?] => node
      case value: JavaRecordPattern[p] => value.copy(components = value.components.map(child(_)))
      case value: JavaInstanceOf[p] => value.copy(value = e(value.value), pattern = child(value.pattern))
      case value: JavaPatternLabel[p] => value.copy(pattern = value.pattern.map(child(_)), guard = value.guard.map(e))
      case value: JavaConstructorCall[p] => value.copy(arguments = value.arguments.map(e))
      case value: JavaFieldAccess[P] => value.copy(receiver = e(value.receiver))
      case value: JavaMethodCall[P] => value.copy(receiver = value.receiver.map(e), arguments = value.arguments.map(e))
      case value: JavaCallOnValue[p] => value.copy(callee = e(value.callee), arguments = value.arguments.map(e))
      case value: JavaSubscript[P] => value.copy(receiver = e(value.receiver), index = e(value.index))
      case value: JavaNew[P] => value.copy(arguments = value.arguments.map(e), body = value.body.map(b))
      case value: JavaArrayCreation[P] => value.copy(dimensions = value.dimensions.map(e), initializer = value.initializer.map(child(_)))
      case value: JavaArrayInitializer[P] => value.copy(values = value.values.map(e))
      case value: JavaAssignmentExpression[P] => value.copy(target = e(value.target), value = e(value.value))
      case value: JavaCompoundAssignmentExpression => value.copy(target = e(value.target), value = e(value.value))
      case value: JavaNarrowed[p] => value.copy(value = e(value.value))
      case value: JavaLambda[p] => value.copy(body = b(value.body))
      case value: JavaSwitchExpression[p] => value.copy(selector = e(value.selector), cases = value.cases.map(child(_)))
      case value: JavaMethodReference[p] => value.copy(receiver = value.receiver.map(e))
      case value: JavaConditional[p] => value.copy(condition = e(value.condition), whenTrue = e(value.whenTrue), whenFalse = e(value.whenFalse))
      case value: JavaBinary[P] => value.copy(left = e(value.left), right = e(value.right))
      case value: JavaUnary[P] => value.copy(operand = e(value.operand))
      case value: JavaUpdate[p] => value.copy(operand = e(value.operand))
      case value: JavaCast[P] => value.copy(operand = e(value.operand))
      case value: JavaParenthesized[P] => value.copy(expression = e(value.expression))
    }
  }
}
