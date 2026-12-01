package it.evadid.vm.pipeline.neutral

import it.evadid.vm.pipeline.ast.GenericAstElement
import it.evadid.vm.pipeline.neutral.NeutralExpression as E
import it.evadid.vm.pipeline.neutral.NeutralStatement as S

/** Structure of the neutral layer: its children, its nested statement bodies and the names it uses. */
object NeutralTree {
  def children(node: NeutralElement): Seq[GenericAstElement] = node match {
    case program: NeutralProgram => program.statements
    case definition: S.ClassDef => definition.fields.flatMap(field => field.initial.toSeq ++ field.assigned.map(_._1)) ++ definition.methods
    case definition: S.FunctionDef => definition.body
    case S.Declare(_, _, initial) => initial.toSeq
    case S.Assign(_, _, value) => Seq(value)
    case S.AssignMember(receiver, _, value) => Seq(receiver, value)
    case S.AssignIndex(receiver, index, value) => Seq(receiver, index, value)
    case S.If(condition, thenBody, elseBody) => (condition +: thenBody) ++ elseBody
    case S.While(condition, body) => condition +: body
    case S.Repeat(times, body) => times +: body
    case S.For(_, start, end, body, _, _) => Seq(start, end) ++ body
    case S.Return(value) => value.toSeq
    case S.Evaluate(value) => Seq(value)
    case _: S.Global | _: S.Comment | S.Pass | _: S.Unsupported => Nil
    case E.Unary(_, operand) => Seq(operand)
    case E.Binary(_, left, right) => Seq(left, right)
    case E.Call(_, arguments) => arguments
    case E.MethodCall(receiver, _, arguments) => receiver +: arguments
    case E.Member(receiver, _) => Seq(receiver)
    case E.Construct(_, arguments) => arguments
    case E.ListOf(items, _) => items
    case E.ListFilled(length, value, _) => Seq(length, value)
    case E.Index(receiver, index, _) => Seq(receiver, index)
    case _: E.Literal | E.NoneValue | _: E.Name | E.Self | _: E.Unsupported => Nil
  }

  /** `statement` with each nested statement body (of branches, loops and functions) replaced by `update` of it. */
  def withBodies(statement: NeutralStatement)(update: Seq[NeutralStatement] => Seq[NeutralStatement]): NeutralStatement = statement match {
    case branch: S.If => branch.copy(thenBody = update(branch.thenBody), elseBody = update(branch.elseBody))
    case loop: S.While => loop.copy(body = update(loop.body))
    case loop: S.Repeat => loop.copy(body = update(loop.body))
    case loop: S.For => loop.copy(body = update(loop.body))
    case definition: S.FunctionDef => definition.copy(body = update(definition.body))
    case definition: S.ClassDef => definition.copy(methods = definition.methods.map(method => method.copy(body = update(method.body))))
    case other => other
  }

  /** The variable names `node` reads, assigns or declares, nested functions included. */
  def names(node: NeutralElement): Set[String] = {
    val own: Set[String] = node match {
      case E.Name(name) => Set(name)
      case S.Declare(name, _, _) => Set(name)
      case S.Assign(name, _, _) => Set(name)
      case S.For(variable, _, _, _, _, _) => Set(variable)
      case S.Global(globals) => globals.toSet
      case definition: S.FunctionDef => definition.parameters.map(_.name).toSet
      case _ => Set.empty
    }
    own ++ node.children.collect { case child: NeutralElement => child }.flatMap(names)
  }

  /** How often `node` names the variable `name` (reads, assignments, declarations, loop counters, parameters). */
  def occurrences(node: NeutralElement, name: String): Int = {
    val own = node match {
      case E.Name(`name`) | S.Declare(`name`, _, _) | S.Assign(`name`, _, _) => 1
      case S.For(`name`, _, _, _, _, _) => 1
      case S.Global(globals) => globals.count(_ == name)
      case definition: S.FunctionDef => definition.parameters.count(_.name == name)
      case _ => 0
    }
    own + node.children.collect { case child: NeutralElement => occurrences(child, name) }.sum
  }
}
