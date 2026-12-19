package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.binding.TypeEvidence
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

  /** Whether the first of `statements` mentioning the variable `name` (a key) declares it: an assignment that does not
    * mention it, a loop counting with it, or a loop not reading it whose body's first statement mentioning it does
    * (a nested loop's counter belongs to that loop).
    */
  def setFirst(statements: Seq[NeutralStatement], name: String): Boolean = statements.find(mentions(_, name)).exists {
    case loop: S.For if key(loop.variable) == name => !reads(loop.start, name) && !reads(loop.endInclusive, name)
    case loop: S.ForEach if key(loop.variable) == name => !reads(loop.collection, name)
    case S.Assign(target, _, value, _) => key(target) == name && !mentions(value, name)
    case loop: S.For => !reads(loop.start, name) && !reads(loop.endInclusive, name) && setFirst(loop.body, name)
    case loop: S.ForEach => !reads(loop.collection, name) && setFirst(loop.body, name)
    case loop: S.While => !reads(loop.condition, name) && setFirst(loop.body, name)
    case loop: S.Repeat => !reads(loop.times, name) && setFirst(loop.body, name)
    case _ => false
  }

  /** Whether `statements` may read the variable `name` (a key) before they set it. */
  def mayReadUnset(statements: Seq[NeutralStatement], name: String): Boolean =
    statements.iterator.map(firstUse(_, name)).collectFirst { case Some(set) => set }.contains(false)

  /** Whether `statement` sets `name` on every path before reading it (`Some(true)`), may read it first (`Some(false)`)
    * or neither: it does not use it, or sets it on some paths only.
    */
  private def firstUse(statement: NeutralStatement, name: String): Option[Boolean] = {
    def first(body: Seq[NeutralStatement]) = body.iterator.map(firstUse(_, name)).collectFirst { case Some(set) => set }

    // A loop's body may not run: what it sets is set on some paths only.
    def loop(head: Seq[NeutralElement], body: Seq[NeutralStatement]) =
      if head.exists(reads(_, name)) || first(body).contains(false) then Some(false) else None

    statement match {
      case _ if !mentions(statement, name) => None
      case S.Assign(target, _, value, _) if key(target) == name => Some(!reads(value, name))
      case S.If(condition, thenBody, elseBody, _) if !reads(condition, name) =>
        (first(thenBody), first(elseBody)) match {
          case (Some(false), _) | (_, Some(false)) => Some(false)
          case (Some(true), Some(true)) => Some(true)
          case _ => None
        }
      case counting: S.For if key(counting.variable) == name => Some(!reads(counting.start, name) && !reads(counting.endInclusive, name))
      case counting: S.For => loop(Seq(counting.start, counting.endInclusive), counting.body)
      case each: S.ForEach if key(each.variable) != name => loop(Seq(each.collection), each.body)
      case repeated: S.While => loop(Seq(repeated.condition), repeated.body)
      case repeated: S.Repeat => loop(Seq(repeated.times), repeated.body)
      case _ => Some(false)
    }
  }

  /** The functions `node` calls, by name. */
  def calls(node: NeutralElement): Set[String] = nodes(node).collect { case E.Call(path, _) => path.mkString(".") }.toSet

  /** `statements` of one scope with each variable declared on its first binding: the first assignment of a name that
    * `declares` (by key) declares it, with the type the source declares for its name (`declared`) or else untyped
    * (typed by the inference), and every counting loop counts with a variable of its declared type unless the scope has
    * one. Nested scopes (functions) are not entered.
    */
  def typed(statements: Seq[NeutralStatement], declares: String => Boolean, declared: String => Option[BeDataType]): Seq[NeutralStatement] = {
    def scope(statements: Seq[NeutralStatement], bound: Set[String]): (Seq[NeutralStatement], Set[String]) =
      statements.foldLeft((Vector.empty[NeutralStatement], bound)) { case ((done, bound), statement) =>
        val (typedStatement, after) = statementIn(statement, bound)
        (done :+ typedStatement, after)
      }

    def statementIn(value: NeutralStatement, bound: Set[String]): (NeutralStatement, Set[String]) = value match {
      case S.Assign(name, None, assigned, origin) if !bound(key(name)) && declares(key(name)) =>
        (declared(name).fold(S.Declare(name, None, Some(assigned), origin))(dataType =>
          S.Assign(name, Some(TypeEvidence.neutral(dataType)), assigned, origin)), bound + key(name))
      case assignment: S.Assign => (assignment, bound + key(assignment.name))
      case declaration: S.Declare => (declaration, bound + key(declaration.name))
      case loop: S.For =>
        val (body, after) = scope(loop.body, bound + key(loop.variable))
        (loop.copy(body = body, typeHint = loop.typeHint.orElse(declared(loop.variable).map(TypeEvidence.neutral))), after)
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
