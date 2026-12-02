package it.evadid.vm.parsing.source

import it.evadid.vm.pipeline.layer.Phase.Parsed
import it.evadid.vm.pipeline.pythoncode.{PythonAssignment, PythonAstElement, PythonAttribute, PythonClassDef, PythonExpression, PythonFunctionDef,
  PythonModule, PythonName, PythonStatement, PythonSubscript}

/** The declarations of a Python text that the structure editors work with, read from its syntax tree
  * ([[PythonSource.syntax]]), which holds them whether they have a shared form or not (`*args`, decorators with
  * arguments): the module's classes with their methods, and its functions. Lines the grammar cannot read declare
  * nothing. Spans cover whole lines: from the start of the first line (a decorator's) to
  * the end of the last one, its line break included.
  */
final case class PythonDeclarations(classes: Vector[PythonClassDeclaration], functions: Vector[PythonFunctionDeclaration],
    attributes: Vector[PythonAttributeDeclaration] = Vector.empty)

/** A class with its methods, its attributes and its base classes as written (`Shape`, `abc.ABC`). */
final case class PythonClassDeclaration(name: String, span: SourceSpan, functions: Vector[PythonFunctionDeclaration],
    attributes: Vector[PythonAttributeDeclaration] = Vector.empty, bases: Vector[String] = Vector.empty)

/** An attribute: a name a class body or the module assigns (`isClassAttribute`), or `self.name` assigned in `__init__`
  * (also through a subscript); the first assignment of a name declares it, with its type hint.
  */
final case class PythonAttributeDeclaration(name: String, owner: Option[String], typeHint: Option[String], isClassAttribute: Boolean,
    span: SourceSpan, code: String)

/** A function or method (`owner` names its class): decorators as written (`@staticmethod`), parameters as written
  * (`count: int = 3`, named `count`), its return hint and `code`, its text without its indentation.
  */
final case class PythonFunctionDeclaration(name: String, owner: Option[String], decorators: Vector[String],
    parameters: Vector[PythonParameterDeclaration], returnType: Option[String], span: SourceSpan, code: String)

/** A parameter as written (`count: int = 3`, `*args`), named without its stars; `/` and a bare `*` have no name. */
final case class PythonParameterDeclaration(name: String, text: String)

object PythonDeclarations {
  def apply(source: String, syntax: PythonModule[Parsed]): PythonDeclarations = {
    val lines = SourceLines(source)
    def wholeLines(span: SourceSpan): SourceSpan = {
      val lineBreak = source.indexOf('\n', span.end)
      lines.span(SourceText.indentationStart(source, span.start), if lineBreak < 0 then source.length else lineBreak + 1)
    }
    def function(owner: Option[String], name: String, decorators: Vector[String], parameters: Vector[PythonParameterDeclaration],
        returnType: Option[String], span: SourceSpan) = {
      val whole = wholeLines(span)
      PythonFunctionDeclaration(name, owner, decorators.map("@" + _), parameters, returnType, whole, SourceText.dedent(whole.text(source)))
    }
    def functionsIn(statements: Vector[PythonStatement[Parsed]], owner: Option[String]): Vector[PythonFunctionDeclaration] = statements.collect {
      case definition: PythonFunctionDef[Parsed] => function(owner, definition.name, definition.decorators, definition.parameters.map(parameter =>
        PythonParameterDeclaration(parameter.name, parameter.span.text(source))), definition.returnType.map(_.spelling), definition.span)
    }
    /** The attribute an assignment defines: a plain name in a class body or the module, `self.name` anywhere. */
    def attribute(target: PythonExpression[Parsed], classBody: Boolean): Option[(String, Boolean)] = target match {
      case PythonName(_, name) if classBody => Some(name -> true)
      case PythonAttribute(_, PythonName(_, "self"), name) => Some(name -> false)
      case PythonSubscript(_, receiver, _) => attribute(receiver, classBody)
      case _ => None
    }
    def attributesIn(node: PythonAstElement[Parsed], owner: Option[String], classBody: Boolean): Vector[PythonAttributeDeclaration] = node match {
      case assignment: PythonAssignment[Parsed] if attribute(assignment.target, classBody).nonEmpty =>
        val (name, isClassAttribute) = attribute(assignment.target, classBody).get
        Vector(PythonAttributeDeclaration(name, owner, assignment.typeHint.map(_.spelling), isClassAttribute, assignment.span,
          assignment.span.text(source).trim))
      case _: PythonClassDef[Parsed] => Vector.empty
      case function: PythonFunctionDef[Parsed] if function.name == "__init__" && owner.nonEmpty =>
        function.body.statements.flatMap(attributesIn(_, owner, classBody = false))
      case _: PythonFunctionDef[Parsed] => Vector.empty
      case other => other.children.toVector.collect { case child: PythonAstElement[Parsed] @unchecked => child }.flatMap(attributesIn(_, owner, classBody))
    }
    def baseName(base: PythonExpression[Parsed]): Option[String] = base match {
      case PythonName(_, name) => Some(name)
      case PythonAttribute(_, _, name) => Some(name)
      case _ => None
    }
    PythonDeclarations(syntax.statements.collect { case owner: PythonClassDef[Parsed] =>
      PythonClassDeclaration(owner.name, wholeLines(owner.span), functionsIn(owner.members, Some(owner.name)),
        owner.members.flatMap(attributesIn(_, Some(owner.name), classBody = true)).distinctBy(_.name), owner.bases.flatMap(baseName))
    }, functionsIn(syntax.statements, None), syntax.statements.flatMap(attributesIn(_, None, classBody = true)).distinctBy(_.name))
  }
}
