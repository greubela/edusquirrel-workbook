package it.evadid.vm.conversion.views

import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.conversion.neutral.NeutralType
import it.evadid.vm.conversion.pythoncode.*

/** Python's declaration instance. A typed traversal keeps GenericAstElement out of query consumers. */
private[conversion] object PythonDeclarationQueries extends Declarations[PythonAstElement[Parsed]] {
  private def visibility(name: String): BeVisibility = PythonMemberVisibility.of(name).fold(BeVisibility.Public)(_._2)

  /** The options of `@dataclass` that change its constructor's parameters. */
  private val constructorOption = """\b(?:init|kw_only)\s*=""".r

  def apply(source: String, tree: PythonAstElement[Parsed]): ProgramDeclarations = {
    val children = Children[PythonAstElement[Parsed]]
    val lines = SourceLines(source)

    def wholeLines(span: SourceSpan): SourceSpan = {
      val lineBreak = source.indexOf('\n', span.end)
      lines.span(SourceText.indentationStart(source, span.start), if lineBreak < 0 then source.length else lineBreak + 1)
    }

    /** Whether a function's body returns a value other than `None`, not counting nested definitions; one that yields
      * returns a generator.
      */
    def returnsValue(nodes: Seq[PythonAstElement[Parsed]]): Boolean = nodes.exists {
      case PythonReturn(_, value) => value.exists {
        case PythonLiteral(_, PythonLiteralKind.NoneValue, _) => false
        case _ => true
      }
      case _: PythonYield[?] => true
      case _: PythonFunctionDef[Parsed] | _: PythonClassDef[Parsed] => false
      case other => returnsValue(children.children(other))
    }

    def function(value: PythonFunctionDef[Parsed], owner: Option[String]): FunctionDeclaration = {
      val span = wholeLines(value.span)
      val decorators = value.decorators.map("@" + _)
      val parameters = value.parameters.map(parameter => ParameterDeclaration(parameter.name, parameter.typeHint.map(_.spelling),
        parameter.typeHint.map(PythonTypeLowering.lowered), parameter.span.text(source), Set(PythonParameterKind.PositionalOnlyMarker, PythonParameterKind.KeywordOnlyMarker)(parameter.kind), parameter.default.nonEmpty))

      def nested(nodes: Seq[PythonAstElement[Parsed]]): Vector[FunctionDeclaration] = nodes.toVector.flatMap {
        case definition: PythonFunctionDef[Parsed] => Vector(function(definition, None))
        case _: PythonClassDef[Parsed] => Vector.empty
        case other => nested(children.children(other))
      }

      FunctionDeclaration(value.name, owner, DeclarationModifiers(visibility(value.name),
        owner.isEmpty || decorators.exists(Set("@staticmethod", "@classmethod")), decorators.contains("@abstractmethod")),
        value.returnType.map(_.spelling), value.returnType.map(PythonTypeLowering.lowered), returnsValue(value.body.statements), parameters, true, value.name == "__init__" && owner.nonEmpty, value.span, span,
        SourceText.dedent(span.text(source)), Some(value.body.span), decorators, nested(value.body.statements))
    }

    def functions(nodes: Seq[PythonAstElement[Parsed]], owner: Option[String]): Vector[FunctionDeclaration] = nodes.toVector.flatMap {
      case value: PythonFunctionDef[Parsed] => Vector(function(value, owner))
      case _: PythonClassDef[Parsed] => Vector.empty
      case other => functions(children.children(other), owner)
    }

    def attribute(target: PythonExpression[Parsed], classBody: Boolean): Option[(String, Boolean)] = target match {
      case PythonName(_, name) if classBody => Some(name -> true)
      case PythonAttribute(_, PythonName(_, "self"), name) => Some(name -> false)
      case PythonSubscript(_, receiver, _) => attribute(receiver, classBody)
      case _ => None
    }

    def attributes(node: PythonAstElement[Parsed], owner: Option[String], classBody: Boolean): Vector[AttributeDeclaration] = node match {
      case value: PythonAssignment[Parsed] if attribute(value.target, classBody).nonEmpty =>
        val (name, static) = attribute(value.target, classBody).get
        Vector(AttributeDeclaration(name, owner, DeclarationModifiers(visibility(name), static), value.typeHint.map(_.spelling),
          value.typeHint.map(PythonTypeLowering.lowered), value.value.map(_.span.text(source)), value.span, value.span.text(source).trim))
      case _: PythonClassDef[Parsed] => Vector.empty
      case value: PythonFunctionDef[Parsed] if value.name == "__init__" && owner.nonEmpty =>
        value.body.statements.flatMap(attributes(_, owner, false))
      case _: PythonFunctionDef[Parsed] => Vector.empty
      case other => children.children(other).toVector.flatMap(attributes(_, owner, classBody))
    }

    /** The constructor `@dataclass` writes: its parameters are the annotated fields in order, without class variables. */
    def generated(value: PythonClassDef[Parsed]): Option[GeneratedConstructor] =
      value.decorators.find(decorator => Set("dataclass", "dataclasses.dataclass")(decorator.takeWhile(_ != '(').trim)).map { decorator =>
        val fields = value.members.toVector.collect {
          case field@PythonAssignment(_, PythonName(_, name), Some(hint), initial) if !hint.isInstanceOf[PythonTypeHint.ClassVar] => (field, name, hint, initial)
        }
        val chosen = fields.exists {
          case (_, _, _, Some(PythonCall(_, PythonName(_, "field") | PythonAttribute(_, _, "field"), _))) => true
          case (_, _, hint, _) => Set("KW_ONLY", "dataclasses.KW_ONLY")(hint.spelling)
        }
        if chosen || constructorOption.findFirstIn(decorator).nonEmpty then GeneratedConstructor.Unread
        else GeneratedConstructor.Of(fields.map((field, name, hint, initial) => ParameterDeclaration(name, Some(hint.spelling),
          Some(PythonTypeLowering.lowered(hint)), field.span.text(source).trim, hasDefault = initial.nonEmpty)))
      }

    val nodes = tree match {
      case module: PythonModule[Parsed] => module.statements
      case node: PythonStatement[Parsed] => Vector(node)
      case _ => Vector.empty
    }
    val ownAbstractBase = nodes.exists { case owner: PythonClassDef[Parsed] => owner.name == PythonUnsupported.abstractBase; case _ => false }

    def classes(nodes: Seq[PythonAstElement[Parsed]], outer: Option[String]): Vector[ClassDeclaration] = nodes.toVector.flatMap {
      case value: PythonClassDef[Parsed] =>
        val owner = Some(value.name)
        val members = functions(value.members, owner) ++ value.members.flatMap(attributes(_, owner, true)).distinctBy(_.name) ++
          value.members.collect {
            case statement: PythonPass[Parsed] => OtherMemberDeclaration(owner, statement.span, statement.span.text(source), SourceMemberKind.EmptyBody)
            case statement if !statement.isInstanceOf[PythonComment[Parsed]] && !statement.isInstanceOf[PythonFunctionDef[Parsed]] && !statement.isInstanceOf[PythonAssignment[Parsed]] =>
              OtherMemberDeclaration(owner, statement.span, statement.span.text(source))
          }
        val bases = value.bases.filterNot(base => !ownAbstractBase && PythonUnsupported.marksAbstract(base)).flatMap {
          case PythonName(_, name) => Some(name)
          case PythonAttribute(_, _, name) => Some(name)
          case _ => None
        }
        ClassDeclaration(value.name, wholeLines(value.span), value.body.span, outer, members.sortBy(_.span.start),
          DeclarationModifiers(visibility(value.name)), baseTypes = bases, supertypes = bases.map(NeutralType.Named(_)),
          generated = generated(value)) +: classes(value.members, owner)
      case value: PythonFunctionDef[Parsed] => classes(value.body.statements, Some(value.name))
      case other => classes(children.children(other), outer)
    }

    ProgramDeclarations(classes(nodes, None), functions(nodes, None), attributes(tree, None, true).distinctBy(_.name))
  }
}
