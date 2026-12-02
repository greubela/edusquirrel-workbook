package it.evadid.vm.pipeline.uml

import it.evadid.core.datastructures.uml.*
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.{PythonAttributeDeclaration, PythonDeclarations, PythonFunctionDeclaration}
import it.evadid.vm.pipeline.{Pipeline, PipelineStepInfo, StepResult, SyncPipeline}
import it.evadid.vm.pipeline.ControllerPipelines.PythonRead

/** A Python text in the language-independent UML model, read from its declarations ([[PythonDeclarations]], the
  * structure editors' reading): a box for its module code (functions and module variables, all static) and one per
  * class with its attributes (class attributes static, `self` attributes of `__init__` not) and methods in source
  * order, overloads numbered by occurrence. Visibility follows Python's leading underscores; static and class methods
  * are static, `@abstractmethod` ones abstract. Base classes are inheritance relations. The module box is unnamed and a
  * class box keyed by its class name; callers that store them under other keys replace them.
  */
object PythonUmlClasses {
  /** A text's module box and its classes. */
  final case class PythonUml(module: UmlClass, classes: UmlClassDiagram)

  /** Cached by the module's text: editors ask for the diagram of an unchanged class many times. */
  val step: SyncPipeline[PythonRead, PythonUml] = Pipeline.syncFromFunction[PythonRead, PythonUml](
    PipelineStepInfo("python-uml-classes", "Draw the Python classes", "Python-Klassen zeichnen"))(read => StepResult.Succeeded(apply(read)))
    .cachedBy(_.source, Some(256))

  def apply(read: PythonRead): PythonUml = {
    val declarations = PythonDeclarations(read.source, read.program.globalCode.head)
    PythonUml(box("", read.source.trim, declarations.attributes, declarations.functions, module = true),
      UmlClassDiagram(declarations.classes.map(owner => box(owner.name, owner.span.text(read.source).trim, owner.attributes, owner.functions,
        module = false)), declarations.classes.flatMap(owner => owner.bases.filterNot(_ == "object")
        .map(base => UmlRelation(owner.name, base, UmlRelation.Kind.Inheritance)))))
  }

  def visibility(name: String): UmlVisibility =
    if name.startsWith("__") && !name.endsWith("__") then UmlVisibility.Private
    else if name.startsWith("_") && !name.endsWith("__") then UmlVisibility.Protected
    else UmlVisibility.Public

  private def box(name: String, code: String, attributes: Vector[PythonAttributeDeclaration], functions: Vector[PythonFunctionDeclaration],
      module: Boolean): UmlClass = {
    val attributeMembers = attributes.map { attribute =>
      val visible = visibility(attribute.name)
      UmlMember(UmlEntityKey(name, Some(UmlMemberKey(UmlEntityKind.Attribute, attribute.name, 0))),
        s"${visible.symbol}${attribute.name}${attribute.typeHint.fold("")(": " + _)}", visible, attribute.isClassAttribute, isAbstract = false,
        attribute.code)
    }
    val functionMembers = functions.foldLeft(Vector.empty[UmlMember]) { (done, function) =>
      val parameters = function.parameters.filterNot(parameter => Set("self", "cls")(parameter.name)).map(_.text).mkString(", ")
      val result = function.returnType.filterNot(_ == "None").fold("")(": " + _)
      val visible = visibility(function.name)
      done :+ UmlMember(UmlEntityKey(name, Some(UmlMemberKey(UmlEntityKind.Function, function.name, done.count(_.name == function.name)))),
        s"${visible.symbol}${function.name}($parameters)$result", visible,
        module || function.decorators.exists(value => value == "@staticmethod" || value == "@classmethod"),
        function.decorators.contains("@abstractmethod"), function.code)
    }
    UmlClass(BeEntityName.fromCodeString(name), name, code, isAbstract = false, attributeMembers, functionMembers, UmlClassOrigin.Program)
  }

  /** `box` as the entry `key` stored as `code`: its name and its members' keys are the entry's. */
  def named(box: UmlClass, key: BeEntityName, code: String): UmlClass = {
    val name = key.spelling()
    def rekeyed(members: Seq[UmlMember]) = members.map(member => member.copy(key = member.key.copy(className = name)))
    box.copy(sourceKey = key, name = name, code = code, attributes = rekeyed(box.attributes), functions = rekeyed(box.functions))
  }
}
