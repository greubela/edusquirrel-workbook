package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.layer.{GenericAstElement, SourceSpan}
import it.evadid.vm.conversion.layer.Phase.Parsed

/** The locals Java does not allow ([[it.evadid.vm.conversion.ProgrammingStateConverter.redeclaredLocals]]), read from
  * the Parsed tree: a local, parameter, loop, resource or `catch` variable, or lambda parameter, declared while a local
  * or parameter of the same name of the enclosing method or lambda is in scope (JLS 6.4). Class bodies (fields, a local
  * or anonymous class's methods) start without locals; a block's declarations end with it, each switch case is a block
  * of its own. Loose code at the top of a module is read as a method's body.
  */
private[conversion] object JavaRedeclaredLocals {
  private type Found = Vector[(String, SourceSpan)]

  /** Each redeclaring name with the span where it is written, in source order. */
  def of(unit: JavaCompilationUnit[Parsed]): Found = statements(unit.statements, Set.empty)

  /** The statements of one block, each seeing what the ones before it declared. */
  private def statements(values: Seq[JavaStatement[Parsed]], scope: Set[String]): Found =
    declaring(values, scope)._2

  /** What `values` declare into their block after `scope`, and what they redeclare. */
  private def declaring(values: Seq[JavaStatement[Parsed]], scope: Set[String]): (Set[String], Found) =
    values.foldLeft((scope, Vector.empty: Found)) { case ((known, found), value) =>
      val (declared, more) = statement(value, known)
      (known ++ declared, found ++ more)
    }

  /** A declaration of `name` at `span` where `scope` already holds it. */
  private def redeclared(name: String, span: SourceSpan, scope: Set[String]): Found =
    if scope(name) then Vector(name -> span) else Vector.empty

  /** The names `value` declares into its block, and what it and its parts redeclare. */
  private def statement(value: JavaStatement[Parsed], scope: Set[String]): (Set[String], Found) = value match {
    case declaration: JavaVariableDeclaration[Parsed] =>
      (Set(declaration.name), redeclared(declaration.name, declaration.nameSpan, scope) ++
        declaration.value.toVector.flatMap(nested(_, scope + declaration.name)))
    case declarations: JavaVariableDeclarations[Parsed] => declaring(declarations.declarations, scope) match {
      case (known, found) => (known -- scope, found)
    }
    case JavaLabeled(_, _, labeled) => statement(labeled, scope)
    case loop: JavaFor[Parsed] =>
      val (known, found) = declaring(loop.init, scope)
      (Set.empty, found ++ (loop.condition.toVector ++ loop.update :+ loop.body).flatMap(nested(_, known)))
    case loop: JavaForEach[Parsed] =>
      (Set.empty, statement(loop.variable, scope)._2 ++ nested(loop.iterable, scope) ++ nested(loop.body, scope + loop.variable.name))
    case attempt: JavaTry[Parsed] =>
      val (known, found) = declaring(attempt.resources, scope)
      (Set.empty, found ++ nested(attempt.body, known) ++ attempt.catches.flatMap(clause =>
        statement(clause.parameter, scope)._2 ++ nested(clause.body, scope + clause.parameter.name)) ++
        attempt.finallyBlock.toVector.flatMap(nested(_, scope)))
    case method: JavaMethodDef[Parsed] =>
      val (parameters, found) = declaring(method.parameters, Set.empty)
      (Set.empty, found ++ method.body.toVector.flatMap(nested(_, parameters)))
    case definition: JavaClassDef[Parsed] => (Set.empty, definition.constants.flatMap(constant =>
      constant.arguments.flatMap(nested(_, scope)) ++ constant.body.toVector.flatMap(members)) ++ members(definition.body))
    case other => (Set.empty, other.children.toVector.flatMap(nested(_, scope)))
  }

  /** A class body: its fields' values and initializers start without locals, its methods with their parameters. */
  private def members(body: JavaBlock[Parsed]): Found = body.statements.flatMap {
    case field: JavaVariableDeclaration[Parsed] => field.value.toVector.flatMap(nested(_, Set.empty))
    case fields: JavaVariableDeclarations[Parsed] => fields.declarations.flatMap(_.value).flatMap(nested(_, Set.empty))
    case member => statement(member, Set.empty)._2
  }

  /** A part of a statement: a block of its own, a lambda, an anonymous class, or what its parts hold. */
  private def nested(node: GenericAstElement, scope: Set[String]): Found = node match {
    case block: JavaBlock[Parsed] @unchecked => statements(block.statements, scope)
    case value: JavaStatement[Parsed] @unchecked => statement(value, scope)._2
    case lambda: JavaLambda[Parsed] @unchecked =>
      val (known, found) = lambda.parameters.foldLeft((scope, Vector.empty: Found)) { case ((known, found), (name, span)) =>
        (known + name, found ++ redeclared(name, span, known))
      }
      found ++ nested(lambda.body, known)
    case JavaNew(_, _, arguments, Some(body: JavaBlock[Parsed] @unchecked)) => arguments.flatMap(nested(_, scope)) ++ members(body)
    case other => other.children.toVector.flatMap(nested(_, scope))
  }
}
