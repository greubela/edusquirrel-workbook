package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.layer.{GenericAstElement, SourceSpan}
import it.evadid.vm.conversion.layer.Phase.Parsed

/** Java's locals and where they are in scope, read from the Parsed tree: a local, parameter, loop, resource or `catch`
  * variable, or lambda parameter, is in scope after its declaration until the end of what holds it (JLS 6.3). Class
  * bodies (fields, a local or anonymous class's methods) start without locals; a block's declarations end with it, each
  * switch case is a block of its own. Loose code at the top of a module is read as a method's body. Read for the
  * locals Java does not allow ([[redeclared]]) and the locals in scope at a place ([[inScope]]).
  *
  * TODO: [[JavaToNeutral]] tracks the same scopes again while it lowers the Adjusted tree (its `Scope.locals`, for
  * numeric widths and locals hiding module fields). Lowering should read them from one walk instead; see
  * tmp/pipeline-refactor/GOALS.md, "Open".
  */
private[conversion] object JavaLocals {
  /** A local declared at `span` (a variable's name, a lambda parameter), with its type unless a lambda's parameter. */
  final case class Local(name: String, span: SourceSpan, javaType: Option[JavaType])

  private type Scope = Map[String, Local]

  /** What the walk finds, in source order: each declaration with the locals already in scope, and each statement with
    * the locals in scope within it.
    */
  private enum Note {
    case Declared(local: Local, before: Scope)
    case Within(span: SourceSpan, scope: Scope)
  }
  private type Notes = Vector[Note]

  /** The locals Java does not allow ([[it.evadid.vm.conversion.ProgrammingStateConverter.redeclaredLocals]]): each
    * name declared while a local or parameter of the same name of the enclosing method or lambda is in scope (JLS 6.4),
    * with the span where it is written, in source order.
    */
  def redeclared(unit: JavaCompilationUnit[Parsed]): Vector[(String, SourceSpan)] =
    notes(unit).collect { case Note.Declared(local, before) if before.contains(local.name) => local.name -> local.span }

  /** The locals in scope at `offset`: those of the innermost statement holding it, which ends at it or later. */
  def inScope(unit: JavaCompilationUnit[Parsed], offset: Int): Vector[Local] =
    notes(unit).collect { case Note.Within(span, scope) if span.start < offset && offset <= span.end => scope }
      .lastOption.toVector.flatMap(_.values).sortBy(_.span.start)

  private def notes(unit: JavaCompilationUnit[Parsed]): Notes = statements(unit.statements, Map.empty)

  /** The statements of one block, each seeing what the ones before it declared. */
  private def statements(values: Seq[JavaStatement[Parsed]], scope: Scope): Notes =
    declaring(values, scope)._2

  /** What `values` declare into their block after `scope`, and what the walk finds in them. */
  private def declaring(values: Seq[JavaStatement[Parsed]], scope: Scope): (Scope, Notes) =
    values.foldLeft((scope, Vector.empty: Notes)) { case ((known, found), value) =>
      val (declared, more) = statement(value, known)
      (known ++ declared, found ++ more)
    }

  /** A declaration of `local` while `scope` is in scope. */
  private def declared(local: Local, scope: Scope): Notes = Vector(Note.Declared(local, scope))

  /** The locals `value` declares into its block, and what the walk finds in it and its parts. */
  private def statement(value: JavaStatement[Parsed], scope: Scope): (Scope, Notes) = {
    val (declaring, found) = parts(value, scope)
    (declaring, Note.Within(value.span, scope) +: found)
  }

  private def parts(value: JavaStatement[Parsed], scope: Scope): (Scope, Notes) = value match {
    case declaration: JavaVariableDeclaration[Parsed] =>
      val local = Local(declaration.name, declaration.nameSpan, Some(declaration.javaType))
      (Map(local.name -> local), declared(local, scope) ++ declaration.value.toVector.flatMap(nested(_, scope + (local.name -> local))))
    case declarations: JavaVariableDeclarations[Parsed] => declaring(declarations.declarations, scope) match {
      case (known, found) => (known -- scope.keys, found)
    }
    case JavaLabeled(_, _, labeled) => statement(labeled, scope)
    case loop: JavaFor[Parsed] =>
      val (known, found) = declaring(loop.init, scope)
      (Map.empty, found ++ (loop.condition.toVector ++ loop.update :+ loop.body).flatMap(nested(_, known)))
    case loop: JavaForEach[Parsed] =>
      val (variable, found) = statement(loop.variable, scope)
      (Map.empty, found ++ nested(loop.iterable, scope) ++ nested(loop.body, scope ++ variable))
    case attempt: JavaTry[Parsed] =>
      val (known, found) = declaring(attempt.resources, scope)
      (Map.empty, found ++ nested(attempt.body, known) ++ attempt.catches.flatMap { clause =>
        val (parameter, declaring) = statement(clause.parameter, scope)
        declaring ++ nested(clause.body, scope ++ parameter)
      } ++ attempt.finallyBlock.toVector.flatMap(nested(_, scope)))
    case method: JavaMethodDef[Parsed] =>
      val (parameters, found) = declaring(method.parameters, Map.empty)
      (Map.empty, found ++ method.body.toVector.flatMap(nested(_, parameters)))
    case definition: JavaClassDef[Parsed] => (Map.empty, definition.constants.flatMap(constant =>
      constant.arguments.flatMap(nested(_, scope)) ++ constant.body.toVector.flatMap(members)) ++ members(definition.body))
    case other => (Map.empty, other.children.toVector.flatMap(nested(_, scope)))
  }

  /** A class body: its fields' values and initializers start without locals, its methods with their parameters. */
  private def members(body: JavaBlock[Parsed]): Notes = body.statements.flatMap {
    case field: JavaVariableDeclaration[Parsed] => Note.Within(field.span, Map.empty) +: field.value.toVector.flatMap(nested(_, Map.empty))
    case fields: JavaVariableDeclarations[Parsed] =>
      Note.Within(fields.span, Map.empty) +: fields.declarations.flatMap(_.value).flatMap(nested(_, Map.empty))
    case member => statement(member, Map.empty)._2
  }

  /** A part of a statement: a block of its own, a lambda, an anonymous class, or what its parts hold. */
  private def nested(node: GenericAstElement, scope: Scope): Notes = node match {
    case block: JavaBlock[Parsed] @unchecked => statements(block.statements, scope)
    case value: JavaStatement[Parsed] @unchecked => statement(value, scope)._2
    case lambda: JavaLambda[Parsed] @unchecked =>
      val (known, found) = lambda.parameters.foldLeft((scope, Vector.empty: Notes)) { case ((known, found), (name, span)) =>
        val local = Local(name, span, None)
        (known + (name -> local), found ++ declared(local, known))
      }
      found ++ nested(lambda.body, known)
    case JavaNew(_, _, arguments, Some(body: JavaBlock[Parsed] @unchecked)) => arguments.flatMap(nested(_, scope)) ++ members(body)
    case other => other.children.toVector.flatMap(nested(_, scope))
  }
}
