package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.layer.{GenericAstElement, SourceSpan}
import it.evadid.vm.conversion.layer.Phase.Parsed

/** Java's locals and where they are in scope (JLS 6.3): a local, parameter, loop, resource or `catch` variable, or
  * lambda parameter, is in scope after its declaration until the end of what holds it. Class bodies (fields, a local or
  * anonymous class's methods) start without locals; a block's declarations end with it, each switch case is a block of
  * its own. Loose code at the top of a module is read as a method's body.
  *
  * Shared: the rules of which declarations a construct brings into scope, and for which of its parts, are written once
  * here ([[declares]], [[inFor]], [[inForEach]], [[inMethod]], [[inTry]], [[inCatch]]) and read by both walks that
  * track locals. Not shared: the walks. This one, over the Parsed tree, notes Java's scopes for the locals Java does
  * not allow ([[redeclared]]) and those in scope at a place ([[inScope]]). The lowering's ([[JavaToNeutral]]'s `Scope`)
  * walks the Adjusted tree, whose nodes it needs (values, types) and partly makes itself (a loop's updates as
  * statements, a counter's declaration without its value), and its scopes are not Java's (its own policies, see
  * there), so a table from this walk would neither match its nodes nor answer its questions.
  */
private[conversion] object JavaLocals {
  /** The locals `value` declares into the statements after it in its block. */
  def declares[P](value: JavaStatement[P]): Vector[JavaVariableDeclaration[P]] = value match {
    case declaration: JavaVariableDeclaration[P] @unchecked => Vector(declaration)
    case declarations: JavaVariableDeclarations[?] => declarations.declarations.collect { case declaration: JavaVariableDeclaration[P] @unchecked => declaration }
    case labeled: JavaLabeled[?] => labeled.statement match {
      case inner: JavaStatement[P] @unchecked => declares(inner)
    }
    case _ => Vector.empty
  }

  /** The locals a `for` loop's condition, updates and body see besides those in scope at the loop: its initialisation's. */
  def inFor[P](loop: JavaFor[P]): Vector[JavaVariableDeclaration[P]] = loop.init.flatMap(declares)

  /** The local a for-each loop's body sees besides those in scope at the loop: its variable (its collection does not). */
  def inForEach[P](loop: JavaForEach[P]): Vector[JavaVariableDeclaration[P]] = Vector(loop.variable)

  /** The locals a method's body sees: its parameters, and none of those in scope where the method is declared. */
  def inMethod[P](method: JavaMethodDef[P]): Vector[JavaVariableDeclaration[P]] = method.parameters

  /** The locals a `try` block sees besides those in scope at the statement: its resources'. */
  def inTry(attempt: JavaTry[Parsed]): Vector[JavaVariableDeclaration[Parsed]] = attempt.resources.flatMap(declares)

  /** The local a `catch` block sees besides those in scope at the statement: its parameter. */
  def inCatch(clause: JavaCatchClause[Parsed]): Vector[JavaVariableDeclaration[Parsed]] = Vector(clause.parameter)

  /** A local declared at `span` (a variable's name, a lambda parameter), with its type unless a lambda's parameter. */
  final case class Local(name: String, span: SourceSpan, javaType: Option[JavaType])

  private object Local {
    /** A variable as declared, `[]` after its name in its type. */
    def of(declaration: JavaVariableDeclaration[Parsed]): Local =
      Local(declaration.name, declaration.nameSpan, Some(JavaType.arrayOf(declaration.javaType, declaration.bracketsAfterName)))
  }

  private type Scope = Map[String, Local]

  private def scoped(scope: Scope, declarations: Vector[JavaVariableDeclaration[Parsed]]): Scope =
    scope ++ declarations.map(Local.of).map(local => local.name -> local)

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

  /** The statements of one block, each seeing what the ones before it declare ([[declares]]). */
  private def statements(values: Seq[JavaStatement[Parsed]], scope: Scope): Notes =
    values.foldLeft((scope, Vector.empty: Notes)) { case ((known, found), value) =>
      (scoped(known, declares(value)), found ++ statement(value, known))
    }._2

  /** What the walk finds in `value`, read while `scope` is in scope, and in its parts. */
  private def statement(value: JavaStatement[Parsed], scope: Scope): Notes =
    Note.Within(value.span, scope) +: parts(value, scope)

  private def parts(value: JavaStatement[Parsed], scope: Scope): Notes = value match {
    case declaration: JavaVariableDeclaration[Parsed] =>
      val local = Local.of(declaration)
      Note.Declared(local, scope) +: declaration.value.toVector.flatMap(nested(_, scope + (local.name -> local)))
    case declarations: JavaVariableDeclarations[Parsed] => statements(declarations.declarations, scope)
    case JavaLabeled(_, _, labeled) => statement(labeled, scope)
    case loop: JavaFor[Parsed] =>
      statements(loop.init, scope) ++ (loop.condition.toVector ++ loop.update :+ loop.body).flatMap(nested(_, scoped(scope, inFor(loop))))
    case loop: JavaForEach[Parsed] =>
      statement(loop.variable, scope) ++ nested(loop.iterable, scope) ++ nested(loop.body, scoped(scope, inForEach(loop)))
    case attempt: JavaTry[Parsed] =>
      statements(attempt.resources, scope) ++ nested(attempt.body, scoped(scope, inTry(attempt))) ++ attempt.catches.flatMap { clause =>
        statement(clause.parameter, scope) ++ nested(clause.body, scoped(scope, inCatch(clause)))
      } ++ attempt.finallyBlock.toVector.flatMap(nested(_, scope))
    case method: JavaMethodDef[Parsed] =>
      statements(method.parameters, Map.empty) ++ method.body.toVector.flatMap(nested(_, scoped(Map.empty, inMethod(method))))
    case definition: JavaClassDef[Parsed] => definition.constants.flatMap(constant =>
      constant.arguments.flatMap(nested(_, scope)) ++ constant.body.toVector.flatMap(members)) ++ members(definition.body)
    case other => other.children.toVector.flatMap(nested(_, scope))
  }

  /** A class body: its fields' values and initializers start without locals, its methods with their parameters. */
  private def members(body: JavaBlock[Parsed]): Notes = body.statements.flatMap {
    case field: JavaVariableDeclaration[Parsed] => Note.Within(field.span, Map.empty) +: field.value.toVector.flatMap(nested(_, Map.empty))
    case fields: JavaVariableDeclarations[Parsed] =>
      Note.Within(fields.span, Map.empty) +: fields.declarations.flatMap(_.value).flatMap(nested(_, Map.empty))
    case member => statement(member, Map.empty)
  }

  /** A part of a statement: a block of its own, a lambda, an anonymous class, or what its parts hold. */
  private def nested(node: GenericAstElement, scope: Scope): Notes = node match {
    case block: JavaBlock[Parsed] @unchecked => statements(block.statements, scope)
    case value: JavaStatement[Parsed] @unchecked => statement(value, scope)
    case lambda: JavaLambda[Parsed] @unchecked =>
      val (known, found) = lambda.parameters.foldLeft((scope, Vector.empty: Notes)) { case ((known, found), (name, span)) =>
        val local = Local(name, span, None)
        (known + (name -> local), found :+ Note.Declared(local, known))
      }
      found ++ nested(lambda.body, known)
    case JavaNew(_, _, arguments, Some(body: JavaBlock[Parsed] @unchecked)) => arguments.flatMap(nested(_, scope)) ++ members(body)
    case other => other.children.toVector.flatMap(nested(_, scope))
  }
}
