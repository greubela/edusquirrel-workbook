package it.evadid.vm.pipeline.views

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.parsing.source.{SourceLines, SourceSpan, SourceText}
import it.evadid.vm.pipeline.layer.*
import it.evadid.vm.pipeline.pythoncode.*

/** Python's declaration instance. A typed traversal keeps GenericAstElement out of query consumers. */
object PythonDeclarationQueries extends Declarations[PythonAstElement] {
  private def visibility(name: String): BeVisibility =
    if name.startsWith("__") && !name.endsWith("__") then BeVisibility.Private
    else if name.startsWith("_") && !name.endsWith("__") then BeVisibility.Protected else BeVisibility.Public

  def apply(source: String, tree: PythonAstElement): ProgramDeclarations = {
    val children = Children[PythonAstElement]
    val lines = SourceLines(source)
    def wholeLines(span: SourceSpan): SourceSpan = {
      val lineBreak = source.indexOf('\n', span.end)
      lines.span(SourceText.indentationStart(source, span.start), if lineBreak < 0 then source.length else lineBreak + 1)
    }
    def function(value: PythonFunctionDef, owner: Option[String]): FunctionDeclaration = {
      val span = wholeLines(value.span)
      val decorators = value.decorators.map("@" + _)
      val parameters = value.parameters.map(parameter => ParameterDeclaration(parameter.name, parameter.typeHint.map(_.spelling),
        parameter.span.text(source), Set(PythonParameterKind.PositionalOnlyMarker, PythonParameterKind.KeywordOnlyMarker)(parameter.kind)))
      def nested(nodes: Seq[PythonAstElement]): Vector[FunctionDeclaration] = nodes.toVector.flatMap {
        case definition: PythonFunctionDef => Vector(function(definition, None))
        case _: PythonClassDef => Vector.empty
        case other => nested(children.children(other))
      }
      FunctionDeclaration(value.name, owner, DeclarationModifiers(visibility(value.name),
        owner.isEmpty || decorators.exists(Set("@staticmethod", "@classmethod")), decorators.contains("@abstractmethod")),
        value.returnType.map(_.spelling), parameters, true, value.name == "__init__" && owner.nonEmpty, value.span, span,
        SourceText.dedent(span.text(source)), Some(value.body.span), decorators, nested(value.body.statements))
    }
    def functions(nodes: Seq[PythonAstElement], owner: Option[String]): Vector[FunctionDeclaration] = nodes.toVector.flatMap {
      case value: PythonFunctionDef => Vector(function(value, owner))
      case _: PythonClassDef => Vector.empty
      case other => functions(children.children(other), owner)
    }
    def attribute(target: PythonExpression, classBody: Boolean): Option[(String, Boolean)] = target match {
      case PythonName(_, name) if classBody => Some(name -> true)
      case PythonAttribute(_, PythonName(_, "self"), name) => Some(name -> false)
      case PythonSubscript(_, receiver, _) => attribute(receiver, classBody)
      case _ => None
    }
    def attributes(node: PythonAstElement, owner: Option[String], classBody: Boolean): Vector[AttributeDeclaration] = node match {
      case value: PythonAssignment if attribute(value.target, classBody).nonEmpty =>
        val (name, static) = attribute(value.target, classBody).get
        Vector(AttributeDeclaration(name, owner, DeclarationModifiers(visibility(name), static), value.typeHint.map(_.spelling),
          value.value.map(_.span.text(source)), value.span, value.span.text(source).trim))
      case _: PythonClassDef => Vector.empty
      case value: PythonFunctionDef if value.name == "__init__" && owner.nonEmpty =>
        value.body.statements.flatMap(attributes(_, owner, false))
      case _: PythonFunctionDef => Vector.empty
      case other => children.children(other).toVector.flatMap(attributes(_, owner, classBody))
    }
    def classes(nodes: Seq[PythonAstElement], outer: Option[String]): Vector[ClassDeclaration] = nodes.toVector.flatMap {
      case value: PythonClassDef =>
        val owner = Some(value.name)
        val members = functions(value.members, owner) ++ value.members.flatMap(attributes(_, owner, true)).distinctBy(_.name) ++
          value.members.collect {
            case statement: PythonPass => OtherMemberDeclaration(owner, statement.span, statement.span.text(source), SourceMemberKind.EmptyBody)
            case statement if !statement.isInstanceOf[PythonComment] && !statement.isInstanceOf[PythonFunctionDef] && !statement.isInstanceOf[PythonAssignment] =>
              OtherMemberDeclaration(owner, statement.span, statement.span.text(source))
          }
        val bases = value.bases.flatMap {
          case PythonName(_, name) => Some(name)
          case PythonAttribute(_, _, name) => Some(name)
          case _ => None
        }
        ClassDeclaration(value.name, wholeLines(value.span), value.body.span, outer, members.sortBy(_.span.start),
          DeclarationModifiers(visibility(value.name)), baseTypes = bases) +: classes(value.members, owner)
      case value: PythonFunctionDef => classes(value.body.statements, Some(value.name))
      case other => classes(children.children(other), outer)
    }
    val nodes = tree match {
      case module: PythonModule => module.statements
      case node: PythonStatement => Vector(node)
      case _ => Vector.empty
    }
    ProgramDeclarations(classes(nodes, None), functions(nodes, None), attributes(tree, None, true).distinctBy(_.name))
  }
}
