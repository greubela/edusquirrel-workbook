package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.layer.UpToNormalized

/** Rewrites a Java tree of one phase bottom-up: every node's children are rewritten before the node itself. The rewrite
  * must keep a node's category (a statement stays a statement, an expression an expression, a block a block) and its
  * phase; rewrites that change the phase are [[it.evadid.vm.conversion.layer.PhaseRewrite]]s, which carry the nodes they
  * keep over with a [[JavaPhaseChange]].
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
  def children[P](node: JavaAstElement[P], rewritten: JavaAstElement[P] => JavaAstElement[P]): JavaAstElement[P] = node match {
    case value: JavaNarrowed[p] => value.copy(value = rewritten(value.value).asInstanceOf[JavaExpression[p]])
    case _: JavaUnsupportedStatement | _: JavaUnsupportedExpression | _: JavaCharValue => node
    case _ => structure(node, new JavaPhaseChange[P, P] {
      override def statement(value: JavaStatement[P]): JavaStatement[P] = rewritten(value).asInstanceOf[JavaStatement[P]]

      override def expression(value: JavaExpression[P]): JavaExpression[P] = rewritten(value).asInstanceOf[JavaExpression[P]]

      override def variable(value: JavaVariableDeclaration[P]): JavaVariableDeclaration[P] = rewritten(value).asInstanceOf[JavaVariableDeclaration[P]]

      override def part(value: JavaAstElement[P]): JavaAstElement[P] = rewritten(value)
    })
  }

  /** `node` with each child replaced through `change`, in `change`'s target phase. The phases are phantom types, so one
    * structural map, written for Parsed, serves every phase; the typed entries of [[JavaPhaseChange]] guard which node may
    * reach which phase. [[JavaNarrowed]], [[JavaCharValue]] and the unsupported nodes, which Parsed does not hold, are left to [[children]].
    */
  private[javacode] def structure[P, Q](node: JavaAstElement[P], change: JavaPhaseChange[P, Q]): JavaAstElement[Q] = {
    val parsed = change.asInstanceOf[JavaPhaseChange[Parsed, Parsed]]

    def part[A <: JavaAstElement[Parsed]](value: A): A = parsed.part(value).asInstanceOf[A]

    def e(value: JavaExpression[Parsed]): JavaExpression[Parsed] = parsed.expression(value)

    def s(value: JavaStatement[Parsed]): JavaStatement[Parsed] = parsed.statement(value)

    def b(value: JavaBlock[Parsed]): JavaBlock[Parsed] = part(value)

    def v(value: JavaVariableDeclaration[Parsed]): JavaVariableDeclaration[Parsed] = parsed.variable(value)

    val mapped: JavaAstElement[Parsed] = node.asInstanceOf[JavaAstElement[Parsed]] match {
      case value: JavaCompilationUnit[Parsed] => value.copy(statements = value.statements.map(s))
      case value: JavaBlock[Parsed] => value.copy(statements = value.statements.map(s))
      case value: JavaSwitchCase[Parsed] => value.copy(labels = value.labels.map(e), body = b(value.body))
      case value: JavaCatchClause[Parsed] => value.copy(parameter = v(value.parameter), body = b(value.body))
      case value: JavaAnnotation[Parsed] => value.copy(arguments = value.arguments.map(e))
      case value: JavaEnumConstant[Parsed] => value.copy(arguments = value.arguments.map(e), body = value.body.map(b), annotations = value.annotations.map(part(_)))
      case value@(_: JavaComment[Parsed] | _: JavaUnparsable[Parsed] | _: JavaEmptyStatement[Parsed] | _: JavaPackage[Parsed] | _: JavaImport[Parsed] |
                  _: JavaBreak[?] | _: JavaContinue[?]) => value
      case value: JavaLabeled[Parsed] => value.copy(statement = s(value.statement))
      case value: JavaAssert[Parsed] => value.copy(condition = e(value.condition), message = value.message.map(e))
      case value: JavaSynchronized[Parsed] => value.copy(lock = e(value.lock), body = b(value.body))
      case value: JavaBlockStatement[Parsed] => value.copy(body = b(value.body))
      case value: JavaVariableDeclarations[Parsed] => value.copy(declarations = value.declarations.map(v))
      case value: JavaReturn[Parsed] => value.copy(value = value.value.map(e))
      case value: JavaThrow[Parsed] => value.copy(value = e(value.value))
      case value: JavaYield[Parsed] => value.copy(value = e(value.value))
      case value: JavaIf[Parsed] => value.copy(condition = e(value.condition), thenBlock = b(value.thenBlock), elseBlock = value.elseBlock.map(b))
      case value: JavaWhile[Parsed] => value.copy(condition = e(value.condition), body = b(value.body))
      case value: JavaDoWhile[Parsed] => value.copy(body = b(value.body), condition = e(value.condition))
      case value: JavaFor[Parsed] => value.copy(init = value.init.map(s), condition = value.condition.map(e), update = value.update.map(e), body = b(value.body))
      case value: JavaForEach[Parsed] => value.copy(variable = v(value.variable), iterable = e(value.iterable), body = b(value.body))
      case value: JavaSwitch[Parsed] => value.copy(selector = e(value.selector), cases = value.cases.map(part(_)))
      case value: JavaTry[Parsed] => value.copy(body = b(value.body), catches = value.catches.map(part(_)), finallyBlock = value.finallyBlock.map(b),
        resources = value.resources.map(s))
      case value: JavaClassDef[Parsed] => value.copy(body = b(value.body), components = value.components.map(v), constants = value.constants.map(part(_)),
        annotations = value.annotations.map(part(_)))
      case value: JavaMethodDef[Parsed] => value.copy(parameters = value.parameters.map(v), body = value.body.map(b), defaultValue = value.defaultValue.map(e),
        annotations = value.annotations.map(part(_)))
      case value: JavaVariableDeclaration[Parsed] => value.copy(value = value.value.map(e), annotations = value.annotations.map(part(_)))
      case value: JavaAssignment[Parsed] => value.copy(target = e(value.target), value = e(value.value))
      case value: JavaCompoundAssignment => value.copy(target = e(value.target), value = e(value.value))
      case value: JavaExpressionStatement[Parsed] => value.copy(expression = e(value.expression))
      case value@(_: JavaLiteral[Parsed] | _: JavaName[Parsed] | _: JavaThis[Parsed] | _: JavaSuper[Parsed] | _: JavaClassLiteral[?] |
                  _: JavaQualifiedThis[?] | _: JavaTypePattern[?]) => value
      case value: JavaRecordPattern[Parsed] => value.copy(components = value.components.map(part(_)))
      case value: JavaInstanceOf[Parsed] => value.copy(value = e(value.value), pattern = part(value.pattern))
      case value: JavaPatternLabel[Parsed] => value.copy(pattern = value.pattern.map(part(_)), guard = value.guard.map(e))
      case value: JavaConstructorCall[Parsed] => value.copy(arguments = value.arguments.map(e))
      case value: JavaFieldAccess[Parsed] => value.copy(receiver = e(value.receiver))
      case value: JavaMethodCall[Parsed] => value.copy(receiver = value.receiver.map(e), arguments = value.arguments.map(e))
      case value: JavaCallOnValue[Parsed] => value.copy(callee = e(value.callee), arguments = value.arguments.map(e))
      case value: JavaSubscript[Parsed] => value.copy(receiver = e(value.receiver), index = e(value.index))
      case value: JavaNew[Parsed] => value.copy(arguments = value.arguments.map(e), body = value.body.map(b))
      case value: JavaArrayCreation[Parsed] => value.copy(dimensions = value.dimensions.map(e), initializer = value.initializer.map(part(_)))
      case value: JavaArrayInitializer[Parsed] => value.copy(values = value.values.map(e))
      case value: JavaAssignmentExpression[Parsed] => value.copy(target = e(value.target), value = e(value.value))
      case value: JavaCompoundAssignmentExpression => value.copy(target = e(value.target), value = e(value.value))
      case value: JavaLambda[Parsed] => value.copy(body = b(value.body))
      case value: JavaSwitchExpression[Parsed] => value.copy(selector = e(value.selector), cases = value.cases.map(part(_)))
      case value: JavaMethodReference[Parsed] => value.copy(receiver = value.receiver.map(e))
      case value: JavaConditional[Parsed] => value.copy(condition = e(value.condition), whenTrue = e(value.whenTrue), whenFalse = e(value.whenFalse))
      case value: JavaBinary[Parsed] => value.copy(left = e(value.left), right = e(value.right))
      case value: JavaUnary[Parsed] => value.copy(operand = e(value.operand))
      case value: JavaUpdate[Parsed] => value.copy(operand = e(value.operand))
      case value: JavaCast[Parsed] => value.copy(operand = e(value.operand))
      case value: JavaParenthesized[Parsed] => value.copy(expression = e(value.expression))
    }
    mapped.asInstanceOf[JavaAstElement[Q]]
  }
}

/** A phase change of a Java tree, `P` to `Q`: what it does with each kind of child. A rewrite handles the nodes it
  * changes and those the target phase drops itself, and carries every other node over with [[carriedStatement]],
  * [[carriedExpression]] or [[carried]]; the compiler checks that its matches cover every node of `P`.
  */
private[conversion] trait JavaPhaseChange[P, Q] {
  def statement(value: JavaStatement[P]): JavaStatement[Q]

  def expression(value: JavaExpression[P]): JavaExpression[Q]

  /** A declaration in a typed place: a parameter, loop variable, catch parameter or record component. */
  def variable(value: JavaVariableDeclaration[P]): JavaVariableDeclaration[Q] = carried(value)

  /** Any other child: a block, annotation, enum constant, switch case, catch clause or pattern. */
  def part(value: JavaAstElement[P]): JavaAstElement[Q] = JavaAstRewrite.structure(value, this)

  /** `node`, which every phase holds, in `Q` with its children changed. */
  final def carried[T[X] <: JavaInEveryPhase[X]](node: T[P]): T[Q] = JavaAstRewrite.structure(node, this).asInstanceOf[T[Q]]

  final def carriedStatement(node: JavaStatement[P] & JavaInEveryPhase[P]): JavaStatement[Q] =
    JavaAstRewrite.structure(node, this).asInstanceOf[JavaStatement[Q]]

  final def carriedExpression(node: JavaExpression[P] & JavaInEveryPhase[P]): JavaExpression[Q] =
    JavaAstRewrite.structure(node, this).asInstanceOf[JavaExpression[Q]]

  /** `node`, a construct without a shared form, in `Q`, which holds such constructs too, with its children changed. */
  final def carriedStatement(node: JavaStatement[P] & JavaUpToNormalizedNode[?])(using Q <:< UpToNormalized): JavaStatement[Q] =
    JavaAstRewrite.structure(node, this).asInstanceOf[JavaStatement[Q]]

  final def carriedExpression(node: JavaExpression[P] & JavaUpToNormalizedNode[?])(using Q <:< UpToNormalized): JavaExpression[Q] =
    JavaAstRewrite.structure(node, this).asInstanceOf[JavaExpression[Q]]
}
