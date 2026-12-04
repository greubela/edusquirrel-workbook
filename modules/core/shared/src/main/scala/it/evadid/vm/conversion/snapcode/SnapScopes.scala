package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.neutral.{NeutralElement, NeutralStatement}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.types.BeDataType

/** The variables Snap code names, compared by [[SnapValueTypes.key]], and the types its scopes give them on the neutral
  * layer: Snap has one variable per name in a scope, so the first binding of a name in a scope declares its type.
  */
private[vm] object SnapScopes {
  import SnapValueTypes.key

  private def nodes(node: NeutralElement): Seq[NeutralElement] = node.subtree.collect { case element: NeutralElement => element }.toSeq

  /** The variables `node` assigns, reads or counts with. */
  def names(node: NeutralElement): Set[String] = nodes(node).collect {
    case S.Assign(name, _, _, _) => key(name)
    case E.Name(name) => key(name)
    case loop: S.For => key(loop.variable)
    case loop: S.ForEach => key(loop.variable)
  }.toSet

  /** Whether `node` assigns, reads or counts with the variable `name` (a key). */
  def mentions(node: NeutralElement, name: String): Boolean = names(node)(name)

  /** Whether `node` reads the variable `name` (a key). */
  def reads(node: NeutralElement, name: String): Boolean = nodes(node).exists {
    case E.Name(used) => key(used) == name
    case _ => false
  }

  /** The variables of the loops in `statements`. */
  def counters(statements: Seq[NeutralStatement]): Set[String] = statements.flatMap(nodes).collect {
    case loop: S.For => key(loop.variable)
    case loop: S.ForEach => key(loop.variable)
  }.toSet

  /** The functions `node` calls, by name. */
  def calls(node: NeutralElement): Set[String] = nodes(node).collect { case E.Call(path, _) => path.mkString(".") }.toSet

  /** `statements` of one scope with the type of each variable on its first binding: the first assignment of a name
    * that `declares` (by key) declares it with `typeOf` its name, and every counting loop counts with a variable of that
    * type unless the scope has one. Nested scopes (functions) are not entered.
    */
  def typed(statements: Seq[NeutralStatement], declares: String => Boolean, typeOf: String => BeDataType): Seq[NeutralStatement] = {
    def scope(statements: Seq[NeutralStatement], bound: Set[String]): (Seq[NeutralStatement], Set[String]) =
      statements.foldLeft((Vector.empty[NeutralStatement], bound)) { case ((done, bound), statement) =>
        val (typedStatement, after) = statementIn(statement, bound)
        (done :+ typedStatement, after)
      }
    def statementIn(value: NeutralStatement, bound: Set[String]): (NeutralStatement, Set[String]) = value match {
      case S.Assign(name, None, assigned, _) if !bound(key(name)) && declares(key(name)) =>
        (S.Assign(name, Some(SnapValueTypes.neutral(typeOf(name))), assigned), bound + key(name))
      case assignment: S.Assign => (assignment, bound + key(assignment.name))
      case declaration: S.Declare => (declaration, bound + key(declaration.name))
      case loop: S.For =>
        val (body, after) = scope(loop.body, bound + key(loop.variable))
        (loop.copy(body = body, typeHint = loop.typeHint.orElse(Some(SnapValueTypes.neutral(typeOf(loop.variable))))), after)
      // The items give a loop's variable its type.
      case loop: S.ForEach =>
        val (body, after) = scope(loop.body, bound + key(loop.variable))
        (loop.copy(body = body), after)
      case branch: S.If =>
        val (thenBody, afterThen) = scope(branch.thenBody, bound)
        val (elseBody, afterElse) = scope(branch.elseBody, afterThen)
        (branch.copy(thenBody = thenBody, elseBody = elseBody), afterElse)
      case loop: S.While =>
        val (body, after) = scope(loop.body, bound)
        (loop.copy(body = body), after)
      case loop: S.Repeat =>
        val (body, after) = scope(loop.body, bound)
        (loop.copy(body = body), after)
      case other => (other, bound)
    }
    scope(statements, Set.empty)._1
  }
}
