package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.diagnostics.CodeLocation
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.intrinsics.OperatorIntrinsics
import it.evadid.vm.conversion.layer.{PatternId, Messages}
import it.evadid.vm.conversion.layer.Program
import it.evadid.vm.conversion.layer.Phase.Normalized
import it.evadid.vm.conversion.layer.SameTypePattern

/** Module 4: a pattern on every module of a Normalized Python program, rewriting its tree bottom-up ([[PythonAstRewrite]]).
  * Normalizing itself ([[NormalizePython]]) runs before.
  */
private[conversion] sealed abstract class PythonTreePattern(override val id: String, override val relevant: Boolean)
  extends SameTypePattern[Program[PythonModule[Normalized]]] {

  /** This pattern, as the origin of the nodes it creates names it. */
  private[pythoncode] val step: PatternId = PatternId(id)

  /** The rewrite of one node; nodes it does not match stay as they are. */
  protected def rewrite: PartialFunction[PythonAstElement[Normalized], PythonAstElement[Normalized]]

  override def matchesPattern(ast: Program[PythonModule[Normalized]]): Boolean = ast.subtree.exists {
    case node: PythonAstElement[Normalized] @unchecked => rewrite.isDefinedAt(node)
    case _ => false
  }

  override protected def astWithReplacement(in: Program[PythonModule[Normalized]]): Program[PythonModule[Normalized]] =
    in.map(module => PythonAstRewrite[Normalized, PythonModule[Normalized]](module)(rewrite))

  override def replacedLocations(ast: Program[PythonModule[Normalized]]): Seq[CodeLocation] =
    ast.subtree.collect { case node: PythonAstElement[Normalized] @unchecked if rewrite.isDefinedAt(node) => node.origin.location }.toSeq

}

/** `if __name__ == "__main__":` holds whenever the program runs, so its body is module code; a final `main()` in it is
  * then the usual entry point. Only a guard without `else` at module level. Relevant: Python is written back without
  * the guard.
  */
private[conversion] object RemoveMainGuard extends PythonTreePattern("python-remove-main-guard", relevant = true) {
  private def guarded(statement: PythonStatement[Normalized]): Option[Vector[PythonStatement[Normalized]]] = statement match {
    case PythonIf(_, PythonBinary(_, PythonName(_, "__name__"), PythonBinaryOperator.Equal, PythonLiteral(_, PythonLiteralKind.Text, raw)),
      thenBlock, elseBlock) if Set("\"__main__\"", "'__main__'")(raw) && elseBlock.forall(_.statements.isEmpty) => Some(thenBlock.statements)
    case _ => None
  }

  /** The guard itself, not the whole module it is rewritten in. */
  override def replacedLocations(ast: Program[PythonModule[Normalized]]): Seq[CodeLocation] =
    ast.globalCode.flatMap(_.statements.filter(guarded(_).nonEmpty).map(statement => statement.origin.location))

  override protected val rewrite: PartialFunction[PythonAstElement[Normalized], PythonAstElement[Normalized]] = {
    case module: PythonModule[Normalized] if module.statements.exists(guarded(_).nonEmpty) =>
      module.copy(statements = module.statements.flatMap(statement => guarded(statement).getOrElse(Vector(statement))))
  }
}

/** What a program imports from the libraries is called by its full name ([[PythonImportedNames]]). Relevant: written back
  * with the full names and their imports.
  */
private[conversion] object ImportedNamesInFull extends PythonTreePattern("python-imported-names-in-full", relevant = true) {
  /** The import statements, not the names they give. */
  override def replacedLocations(ast: Program[PythonModule[Normalized]]): Seq[CodeLocation] =
    ast.subtree.collect { case module: PythonModule[Normalized] @unchecked => PythonImportedNames.others(module) }.flatten.map(_.origin.location).toSeq

  override protected val rewrite: PartialFunction[PythonAstElement[Normalized], PythonAstElement[Normalized]] = {
    case module: PythonModule[Normalized] if PythonImportedNames.others(module).nonEmpty => PythonImportedNames(module, step)
  }
}

/** `print(..., file=sys.stderr)` prints to the error stream: the shared `print_to_err(...)`. Not relevant: Python
  * writes `print_to_err(...)` back as `print(..., file=sys.stderr)`.
  */
private[conversion] object PrintToErrorStream extends PythonTreePattern("python-print-to-error-stream", relevant = false) {
  override protected val rewrite: PartialFunction[PythonAstElement[Normalized], PythonAstElement[Normalized]] = {
    case PythonCall(origin, callee@PythonName(_, "print"), arguments) if arguments.exists(isErrorStream) =>
      PythonCall(origin.replacedBy(step), PythonName(callee.origin.replacedBy(step), "print_to_err"), arguments.filterNot(isErrorStream))
  }

  private def isErrorStream(argument: PythonExpression[Normalized]): Boolean = argument match {
    case PythonKeywordArgument(_, "file", PythonAttribute(_, PythonName(_, "sys"), "stderr")) => true
    case _ => false
  }
}

/** Parentheses the writers leave out: around a name, literal, call, display or other primary, around a whole value (an
  * assigned value, argument, condition or index) and around an arithmetic operation that binds tightly enough where it
  * stands ([[OperatorIntrinsics.bare]]). Elsewhere around an operation they stay. Relevant: written back without them.
  */
private[conversion] object RedundantParenthesesLeftOut extends PythonTreePattern("python-redundant-parentheses-left-out", relevant = true) {
  private type Expression = PythonExpression[Normalized]

  private def primary(value: Expression): Boolean = value match {
    case _: PythonLiteral[?] | _: PythonName[?] | _: PythonParenthesized[?] | _: PythonCall[?] | _: PythonAttribute[?] | _: PythonSubscript[?] |
         _: PythonList[?] | _: PythonTuple[?] | _: PythonSet[?] | _: PythonDict[?] | _: PythonAdjacentStrings[?] => true
    case _ => false
  }

  private def alone(value: PythonAstElement[Normalized]): PythonAstElement[Normalized] = value match {
    case PythonParenthesized(_, inner) => inner
    case _ => value
  }

  /** `value` as an operand, of the binary operator `symbol` as argument `index` if `binary` names them. */
  private def operand(value: Expression, binary: Option[(String, Int)] = None): Expression = value match {
    case PythonParenthesized(_, inner) if primary(inner) => inner
    case PythonParenthesized(_, inner@PythonBinary(_, _, operator, _)) if binary.exists((symbol, index) => OperatorIntrinsics.bare(symbol, index, operator.symbol)) =>
      inner
    case _ => value
  }

  private def leftOut(node: PythonAstElement[Normalized]): PythonAstElement[Normalized] = node match {
    case value: PythonBinary[Normalized] =>
      value.copy(left = operand(value.left, Some(value.operator.symbol -> 0)), right = operand(value.right, Some(value.operator.symbol -> 1)))
    case value: PythonUnary[Normalized] => value.copy(operand = operand(value.operand))
    case value: PythonConditional[Normalized] =>
      value.copy(condition = operand(value.condition), whenTrue = operand(value.whenTrue), whenFalse = operand(value.whenFalse))
    case value: PythonStarred[Normalized] => value.copy(value = operand(value.value))
    case value: PythonAttribute[Normalized] => value.copy(receiver = operand(value.receiver))
    case value: PythonCall[Normalized] => value.copy(callee = operand(value.callee), arguments = value.arguments.map(alone(_).asInstanceOf[Expression]))
    case value: PythonSubscript[Normalized] => value.copy(receiver = operand(value.receiver), indices = value.indices.map(alone(_).asInstanceOf[Expression]))
    case _ => PythonAstRewrite.children(node, alone)
  }

  override protected val rewrite: PartialFunction[PythonAstElement[Normalized], PythonAstElement[Normalized]] =
    Function.unlift(node => Some(leftOut(node)).filter(_ != node))
}

/** A method whose first parameter is not `self` can only be called through its class (`Owner.method()`), so it is the
  * static method `@staticmethod` declares. Not `__init__` and not one already declared static or a class method.
  * Relevant: Python is written back with `@staticmethod`.
  */
private[conversion] object MethodWithoutSelfIsStatic extends PythonTreePattern("python-method-without-self-is-static", relevant = true) {
  private def withoutSelf(member: PythonStatement[Normalized]): Boolean = member match {
    case method: PythonFunctionDef[Normalized] => method.name != "__init__" && !method.decorators.exists(Set("staticmethod", "classmethod")) &&
      !method.parameters.headOption.exists(_.name == "self")
    case _ => false
  }

  /** The methods, not the whole class. */
  override def replacedLocations(ast: Program[PythonModule[Normalized]]): Seq[CodeLocation] =
    ast.subtree.collect { case owner: PythonClassDef[Normalized] @unchecked => owner.members.filter(withoutSelf) }.flatten
      .map(method => method.origin.location).toSeq

  override protected val rewrite: PartialFunction[PythonAstElement[Normalized], PythonAstElement[Normalized]] = {
    case owner: PythonClassDef[Normalized] if owner.members.exists(withoutSelf) =>
      owner.copy(body = owner.body.copy(statements = owner.members.map {
        case method: PythonFunctionDef[Normalized] if withoutSelf(method) =>
          method.copy(origin = method.origin.replacedBy(step), decorators = "staticmethod" +: method.decorators)
        case other => other
      }))
  }
}
