package it.evadid.vm.pipeline.pythoncode

import it.evadid.vm.pipeline.ast.{Declaration, DeclaredParameter, DeclaredVisibility, StructureType, Supertype, SupertypeKind}

/** Python's declarations as written ([[Declaration]]): visibility from leading underscores (`_name` protected, `__name`
  * private, dunder names public), static methods by their decorators, attributes from class-body assignments (class
  * attributes) and from `self.name` assignments in `__init__` (instance attributes).
  */
object PythonDeclarations {
  def visibility(name: String): DeclaredVisibility =
    if name.startsWith("__") && !name.endsWith("__") then DeclaredVisibility.Private
    else if name.startsWith("_") && !name.endsWith("__") then DeclaredVisibility.Protected
    else DeclaredVisibility.Public

  def of(statement: PythonStatement): Vector[Declaration] = statement match {
    case owner: PythonClassDef => Vector(Declaration(StructureType.Class, owner.name, owner.span, visibility(owner.name),
      supertypes = owner.bases.flatMap(baseName).filterNot(_ == "object").map(Supertype(_, SupertypeKind.Extends)),
      members = owner.members ++ owner.members.collect { case init: PythonFunctionDef if init.name == "__init__" => init }
        .flatMap(init => instanceAssignments(init.body.statements))))
    case function: PythonFunctionDef =>
      def decorated(name: String) = function.decorators.exists(decorator => decorator == name || decorator.endsWith("." + name))
      Vector(Declaration(StructureType.Function, function.name, function.span, visibility(function.name),
        isStatic = decorated("staticmethod") || decorated("classmethod"), isAbstract = decorated("abstractmethod"),
        typeText = function.returnType.map(_.spelling).filterNot(_ == "None"),
        parameters = function.parameters.filterNot(parameter => parameter.name == "self" || parameter.name == "cls")
          .map(parameter => DeclaredParameter(parameter.name, parameter.typeHint.map(_.spelling)))))
    case assignment: PythonAssignment => assignment.target match {
      case PythonName(_, name) => Vector(Declaration(StructureType.Variable, name, assignment.span, visibility(name), isStatic = true,
        typeText = assignment.typeHint.map(_.spelling)))
      case PythonAttribute(_, PythonName(_, "self"), name) => Vector(Declaration(StructureType.Variable, name, assignment.span,
        visibility(name), typeText = assignment.typeHint.map(_.spelling)))
      case _ => Vector.empty
    }
    case _ => Vector.empty
  }

  private def baseName(base: PythonExpression): Option[String] = base match {
    case PythonName(_, name) => Some(name)
    case PythonAttribute(_, _, name) => Some(name)
    case _ => None
  }

  /** The `self.name = …` assignments among `statements`, also inside branches and loops, not in nested definitions. */
  private def instanceAssignments(statements: Vector[PythonStatement]): Vector[PythonStatement] = statements.flatMap {
    case assignment @ PythonAssignment(_, PythonAttribute(_, PythonName(_, "self"), _), _, _) => Vector(assignment)
    case _: PythonFunctionDef | _: PythonClassDef => Vector.empty
    case other => other.children.toVector.flatMap {
      case block: PythonBlock => instanceAssignments(block.statements)
      case statement: PythonStatement => instanceAssignments(Vector(statement))
      case _ => Vector.empty
    }
  }
}
