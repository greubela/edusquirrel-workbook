package it.evadid.vm.structure

import it.evadid.core.datastructures.uml.*
import it.evadid.vm.editing.PythonMethodEditing
import it.evadid.vm.parsing.source.{SourceParsing, PythonFunctionStructured}
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.pipeline.pythoncode.{PythonAssignment, PythonAstElement, PythonAttribute, PythonClassDef, PythonExpression, PythonFunctionDef, PythonName, PythonSubscript}
import it.evadid.vm.naming.BeEntityName
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.vm.code.defining.{BeDependency, BeUnknownDependency}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.expressionpython.BeExpressionToPythonString
import it.evadid.workbook.interactions.programming.state.ProgrammingStatePythonStructured

/** Python declarations in the same UML model as Java; unfinished source still exposes its declarations. */
object PythonUmlDiagram {
  def visibility(name: String): UmlVisibility =
    if name.startsWith("__") && !name.endsWith("__") then UmlVisibility.Private
    else if name.startsWith("_") && !name.endsWith("__") then UmlVisibility.Protected
    else UmlVisibility.Public

  def apply(state: ProgrammingStatePythonStructured): UmlClassDiagram =
    UmlClassDiagram(((PythonMethodEditing.module -> state.mainScript) +: state.definedClasses.toVector).map((key, code) =>
      box(key, code, key == PythonMethodEditing.module, UmlClassOrigin.Program)))

  /** Read-only boxes of what a program uses without defining it ([[ExternalUmlClasses]]): the modules of the
    * libraries it calls (`turtle`) and its unknown dependency, so `turtle.spin` is an implied member of `turtle`.
    */
  def external(libraries: Seq[BeDependency], unknown: Option[BeUnknownDependency]): UmlClassDiagram =
    ExternalUmlClasses(libraries.flatMap(pythonLibraryViews).map((name, code) =>
      box(BeEntityName.fromCodeString(name), code, isModule = true, UmlClassOrigin.Library)), unknown)

  /** The Python modules a dependency provides, as declarations without bodies. */
  private def pythonLibraryViews(dependency: BeDependency): Seq[(String, String)] = dependency.structureName match {
    case KnownDependencies.turtle.structureName => Seq("turtle" -> TurtleCommand.turtleClass.methods.map { method =>
      val name = method.functionTypeInfo.displayName.universalInterpretation()
      s"def ${BeExpressionToPythonString.standardTurtleNames.getOrElse(name, name)}(${method.inputs.map(_.name.universalInterpretation()).mkString(", ")}): ..."
    }.mkString("\n"))
    case KnownDependencies.system.structureName => Seq("builtins" -> "def print(*values, file=None): ...")
    case KnownDependencies.fetchText.structureName => Seq("fetch_text" -> "def fetch_text(url: str) -> str: ...")
    case _ => Nil
  }

  /** The box of a module or class source: its functions in source order, overloads numbered by occurrence. */
  private def box(key: BeEntityName, code: String, isModule: Boolean, origin: UmlClassOrigin): UmlClass = {
    val name = key.spelling()
    val parsed = SourceParsing.parse(code, SourceLanguage.Python)
    val functions = PythonMethodEditing.functions(code, isModule).foldLeft(Vector.empty[UmlMember]) { (done, function) =>
      val parameters = function.parameters.filterNot(p => Set("self", "cls")(p.name)).map(_.text).mkString(", ")
      val result = function.returnType.filterNot(_ == "None").fold("")(": " + _)
      val visible = visibility(function.name)
      done :+ UmlMember(UmlEntityKey(name, Some(UmlMemberKey(UmlEntityKind.Function, function.name, done.count(_.name == function.name)))),
        s"${visible.symbol}${function.name}($parameters)$result", visible,
        isModule || function.decorators.exists(value => value == "@staticmethod" || value == "@classmethod"),
        function.decorators.contains("@abstractmethod"), function.code)
    }
    /** The attribute an assignment defines: a plain name in a class body, `self.name` anywhere (also through a subscript). */
    def attribute(target: PythonExpression, classBody: Boolean): Option[String] = target match {
      case PythonName(_, attribute) if classBody => Some(attribute)
      case PythonAttribute(_, PythonName(_, "self"), attribute) => Some(attribute)
      case PythonSubscript(_, receiver, _) => attribute(receiver, classBody)
      case _ => None
    }
    def visit(node: PythonAstElement, classBody: Boolean): Seq[UmlMember] = node match {
      case assignment: PythonAssignment if attribute(assignment.target, classBody).nonEmpty =>
        val identifier = attribute(assignment.target, classBody).get
        val visible = visibility(identifier)
        Seq(UmlMember(UmlEntityKey(name, Some(UmlMemberKey(UmlEntityKind.Attribute, identifier, 0))),
          s"${visible.symbol}$identifier${assignment.typeHint.fold("")(hint => ": " + hint.spelling)}",
          visible, classBody, false, assignment.span.text(code).trim))
      case owner: PythonClassDef => owner.members.flatMap(visit(_, true))
      case function: PythonFunctionDef if function.name == "__init__" => function.body.statements.flatMap(visit(_, false))
      case _: PythonFunctionDef => Nil
      case other => other.children.collect { case child: PythonAstElement => child }.flatMap(visit(_, classBody))
    }
    val attributes = visit(parsed.syntax, isModule).distinctBy(_.name)
    UmlClass(key, name, code, false, attributes, functions, origin)
  }
}
