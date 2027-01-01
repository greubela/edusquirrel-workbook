package it.evadid.vm.conversion.pythoncode

import it.evadid.core.datastructures.language.LanguageSelection
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.conversion.layer.{Children, FunctionDeclaration, Scopes}
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.neutral.NeutralType
import it.evadid.vm.types.BeDataType

/** Python's [[Scopes]]: a function's locals are its parameters and the names it assigns (by `=` or as a `for` loop's
  * target) before the place (Python gives a function one scope), module code's the names the module assigns so; their
  * hints lowered as reading lowers them.
  * Unhinted names have no type.
  */
private[conversion] object PythonScopes extends Scopes[PythonAstElement[Parsed]] {
  private val children = Children[PythonAstElement[Parsed]]

  override def locals(source: String, tree: PythonAstElement[Parsed], offset: Int): Vector[(String, Option[NeutralType])] = {
    def holds(node: PythonAstElement[Parsed]) = node.span.start < offset && offset <= node.span.end

    def enclosing(nodes: Seq[PythonAstElement[Parsed]]): Option[PythonFunctionDef[Parsed]] = nodes.find(holds).flatMap {
      case function: PythonFunctionDef[Parsed] => enclosing(function.body.statements).orElse(Some(function))
      case other => enclosing(children.children(other))
    }

    def assigned(nodes: Seq[PythonAstElement[Parsed]]): Vector[(String, Option[NeutralType])] = nodes.toVector.flatMap {
      case PythonAssignment(origin, PythonName(_, name), hint, _) if origin.span.end <= offset => Vector(name -> hint.map(PythonTypeLowering.lowered))
      case loop: PythonFor[Parsed] => (loop.target match {
        case PythonName(origin, name) if origin.span.end <= offset => Vector(name -> None)
        case _ => Vector.empty
      }) ++ assigned(children.children(loop))
      // A handler's name is its own.
      case handler: PythonExceptHandler[Parsed] =>
        handler.name.filter(_ => holds(handler)).map(_ -> None).toVector ++ assigned(children.children(handler))
      case _: PythonFunctionDef[Parsed] | _: PythonClassDef[Parsed] => Vector.empty
      case other => assigned(children.children(other))
    }

    // A name assigned again without a hint stays the local its first assignment declared.
    def declared(all: Vector[(String, Option[NeutralType])]) = all.zipWithIndex.collect {
      case ((name, declared), index) if declared.nonEmpty || !all.take(index).exists(_._1 == name) => name -> declared
    }

    declared(enclosing(children.children(tree)).fold(assigned(children.children(tree)))(function =>
      function.parameters.filterNot(parameter => Set(PythonParameterKind.PositionalOnlyMarker, PythonParameterKind.KeywordOnlyMarker)(parameter.kind))
        .map(parameter => parameter.name -> parameter.typeHint.map(PythonTypeLowering.lowered)) ++ assigned(function.body.statements)))
  }

  override def receiver(method: FunctionDeclaration): Option[String] =
    Option.when(method.owner.nonEmpty && !method.modifiers.isStatic)(method.parameters.headOption.map(_.name)).flatten

  override val implicitMembers: Boolean = false

  /** The writer's spellings ([[PythonNames]]); the shared tree's names in the default human language. */
  private val names = PythonNames(LanguageSelection.defaultHuman)

  override def typeName(dataType: BeDataType): String = names.typeName(dataType)

  override def parameter(variable: BeDefineVariable): String = names.typed(variable)
}
