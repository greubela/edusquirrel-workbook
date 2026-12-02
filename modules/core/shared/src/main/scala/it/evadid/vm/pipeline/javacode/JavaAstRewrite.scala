package it.evadid.vm.pipeline.javacode

/** Rewrites Java trees bottom-up: every node's children are rewritten before the node itself. The rewrite must keep a
  * node's category (a statement stays a statement, an expression an expression, a block a block).
  */
object JavaAstRewrite {
  def apply[T <: JavaAstElement](node: T)(rewrite: PartialFunction[JavaAstElement, JavaAstElement]): T = {
    def go[A <: JavaAstElement](value: A): A = {
      val rebuilt: JavaAstElement = children(value, go)
      rewrite.applyOrElse(rebuilt, identity).asInstanceOf[A]
    }
    go(node)
  }

  /** Expressions only, e.g. renaming every `Main.x` to `x`. */
  def expressions[T <: JavaAstElement](node: T)(rewrite: PartialFunction[JavaExpression, JavaExpression]): T =
    apply(node) { case expression: JavaExpression if rewrite.isDefinedAt(expression) => rewrite(expression) }

  /** `node` with each child replaced by `child(that child)`. */
  private def children(node: JavaAstElement, rewritten: JavaAstElement => JavaAstElement): JavaAstElement = {
    def child[A <: JavaAstElement](value: A): A = rewritten(value).asInstanceOf[A]
    def e(value: JavaExpression): JavaExpression = child(value)
    def s(value: JavaStatement): JavaStatement = child(value)
    def b(value: JavaBlock): JavaBlock = child(value)
    def v(value: JavaVariableDeclaration): JavaVariableDeclaration = child(value)
    node match {
      case value: JavaCompilationUnit => value.copy(statements = value.statements.map(s))
      case value: JavaBlock => value.copy(statements = value.statements.map(s))
      case value: JavaSwitchCase => value.copy(labels = value.labels.map(e), body = b(value.body))
      case value: JavaCatchClause => value.copy(parameter = v(value.parameter), body = b(value.body))
      case value: JavaAnnotation => value.copy(arguments = value.arguments.map(e))
      case value: JavaEnumConstant => value.copy(arguments = value.arguments.map(e), body = value.body.map(b), annotations = value.annotations.map(child(_)))
      case _: JavaComment | _: JavaUnparsable | _: JavaUnsupportedStatement | _: JavaEmptyStatement | _: JavaPackage | _: JavaImport |
           _: JavaBreak | _: JavaContinue => node
      case value: JavaLabeled => value.copy(statement = s(value.statement))
      case value: JavaAssert => value.copy(condition = e(value.condition), message = value.message.map(e))
      case value: JavaSynchronized => value.copy(lock = e(value.lock), body = b(value.body))
      case value: JavaBlockStatement => value.copy(body = b(value.body))
      case value: JavaVariableDeclarations => value.copy(declarations = value.declarations.map(v))
      case value: JavaReturn => value.copy(value = value.value.map(e))
      case value: JavaThrow => value.copy(value = e(value.value))
      case value: JavaYield => value.copy(value = e(value.value))
      case value: JavaIf => value.copy(condition = e(value.condition), thenBlock = b(value.thenBlock), elseBlock = value.elseBlock.map(b))
      case value: JavaWhile => value.copy(condition = e(value.condition), body = b(value.body))
      case value: JavaDoWhile => value.copy(body = b(value.body), condition = e(value.condition))
      case value: JavaFor => value.copy(init = value.init.map(s), condition = value.condition.map(e), update = value.update.map(e), body = b(value.body))
      case value: JavaForEach => value.copy(variable = v(value.variable), iterable = e(value.iterable), body = b(value.body))
      case value: JavaSwitch => value.copy(selector = e(value.selector), cases = value.cases.map(child(_)))
      case value: JavaTry => value.copy(body = b(value.body), catches = value.catches.map(child(_)), finallyBlock = value.finallyBlock.map(b),
        resources = value.resources.map(s))
      case value: JavaClassDef => value.copy(body = b(value.body), components = value.components.map(v), constants = value.constants.map(child(_)),
        annotations = value.annotations.map(child(_)))
      case value: JavaMethodDef => value.copy(parameters = value.parameters.map(v), body = value.body.map(b), defaultValue = value.defaultValue.map(e),
        annotations = value.annotations.map(child(_)))
      case value: JavaVariableDeclaration => value.copy(value = value.value.map(e), annotations = value.annotations.map(child(_)))
      case value: JavaAssignment => value.copy(target = e(value.target), value = e(value.value))
      case value: JavaExpressionStatement => value.copy(expression = e(value.expression))
      case _: JavaUnsupportedExpression | _: JavaLiteral | _: JavaName | _: JavaThis | _: JavaSuper | _: JavaClassLiteral | _: JavaQualifiedThis | _: JavaTypePattern => node
      case value: JavaRecordPattern => value.copy(components = value.components.map(child(_)))
      case value: JavaInstanceOf => value.copy(value = e(value.value), pattern = child(value.pattern))
      case value: JavaPatternLabel => value.copy(pattern = value.pattern.map(child(_)), guard = value.guard.map(e))
      case value: JavaConstructorCall => value.copy(arguments = value.arguments.map(e))
      case value: JavaFieldAccess => value.copy(receiver = e(value.receiver))
      case value: JavaMethodCall => value.copy(receiver = value.receiver.map(e), arguments = value.arguments.map(e))
      case value: JavaCallOnValue => value.copy(callee = e(value.callee), arguments = value.arguments.map(e))
      case value: JavaSubscript => value.copy(receiver = e(value.receiver), index = e(value.index))
      case value: JavaNew => value.copy(arguments = value.arguments.map(e), body = value.body.map(b))
      case value: JavaArrayCreation => value.copy(dimensions = value.dimensions.map(e), initializer = value.initializer.map(child(_)))
      case value: JavaArrayInitializer => value.copy(values = value.values.map(e))
      case value: JavaAssignmentExpression => value.copy(target = e(value.target), value = e(value.value))
      case value: JavaLambda => value.copy(body = b(value.body))
      case value: JavaSwitchExpression => value.copy(selector = e(value.selector), cases = value.cases.map(child(_)))
      case value: JavaMethodReference => value.copy(receiver = value.receiver.map(e))
      case value: JavaConditional => value.copy(condition = e(value.condition), whenTrue = e(value.whenTrue), whenFalse = e(value.whenFalse))
      case value: JavaBinary => value.copy(left = e(value.left), right = e(value.right))
      case value: JavaUnary => value.copy(operand = e(value.operand))
      case value: JavaUpdate => value.copy(operand = e(value.operand))
      case value: JavaCast => value.copy(operand = e(value.operand))
      case value: JavaParenthesized => value.copy(expression = e(value.expression))
    }
  }
}
