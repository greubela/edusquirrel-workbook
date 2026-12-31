package it.evadid.vm.conversion.views

import it.evadid.vm.conversion.layer.*

import it.evadid.vm.uml.*
import it.evadid.vm.naming.BeEntityName

import it.evadid.vm.conversion.layer.{Pipeline, PipelineStepInfo, StepResult, SyncPipeline}
import it.evadid.vm.conversion.Pipelines.Declared
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage

/** A text of a language whose texts hold module code ([[it.evadid.vm.conversion.project.SourceKind.holdsModuleCode]]:
  * Python, Arduino C) in the language-independent UML model, read from its declarations ([[ProgramDeclarations]], the
  * structure editors' reading): a box for its module code (functions and module variables, all static) and one per
  * class with its attributes (Python's class attributes static, `self` attributes of `__init__` not; an Arduino
  * `struct`'s fields) and methods in source order, overloads numbered by occurrence. Visibility follows the
  * declarations; static and class methods are static, `@abstractmethod` ones abstract. Base classes are inheritance
  * relations. The module box is unnamed and a class box keyed by its class name; callers that store them under other
  * keys replace them.
  */
private[conversion] object ModuleCodeUmlClasses {
  /** A text's module box and its classes. */
  final case class ModuleCodeUml(module: UmlClass, classes: UmlClassDiagram)

  /** The step `info` for texts of `language`, cached by the module's text: editors ask for the diagram of an unchanged class
    * many times.
    */
  def step(info: PipelineStepInfo, language: ProgrammingLanguage): SyncPipeline[Declared, ModuleCodeUml] = Pipeline.syncFromFunction[Declared, ModuleCodeUml](
      info)(read => StepResult.Succeeded(apply(read, language)))
    .cachedBy(_.source, Some(256))

  def apply(read: Declared, language: ProgrammingLanguage): ModuleCodeUml = {
    val declarations = read.declarations
    val classes = declarations.topLevelClasses
    val paths = StructurePath.definitions(declarations, language)
    val boxes = classes.map(owner => box(owner.name, owner.span.text(read.source).trim, owner.attributes, owner.functions, paths,
      StructurePath.find(paths, StructureType.Class, owner.name, owner.span))
      .copy(generatedParameters = owner.generatedParameters))
    val relations = classes.flatMap(owner => owner.baseTypes.filterNot(_ == "object")
      .map(base => UmlRelation(owner.name, base, UmlRelation.Kind.Inheritance)))
    ModuleCodeUml(box("", read.source.trim, declarations.attributes, declarations.functions, paths, Some(StructurePath.moduleCode)),
      UmlClassDiagram(boxes, relations))
  }

  private def box(name: String, code: String, attributes: Vector[AttributeDeclaration], functions: Vector[FunctionDeclaration],
      paths: Vector[StructurePath.Defined], path: Option[StructurePath]): UmlClass = {
    val attributeMembers = attributes.map { attribute =>
      val visible = DeclarationUml.visibility(attribute.modifiers.visibility)
      UmlMember(UmlEntityKey(name, Some(UmlMemberKey(UmlEntityKind.Attribute, attribute.name, 0))),
        s"${visible.symbol}${attribute.name}${attribute.typeText.fold("")(": " + _)}", visible, attribute.modifiers.isStatic, isAbstract = false,
        attribute.code, path = StructurePath.find(paths, StructureType.Variable, attribute.name, attribute.span))
    }
    val functionMembers = functions.foldLeft(Vector.empty[UmlMember]) { (done, function) =>
      val parameters = function.parameters.filterNot(parameter => Set("self", "cls")(parameter.name))
      val result = function.returnType.filterNot(_ == "None").fold("")(": " + _)
      val visible = DeclarationUml.visibility(function.modifiers.visibility)
      done :+ UmlMember(UmlEntityKey(name, Some(UmlMemberKey(UmlEntityKind.Function, function.name, done.count(_.name == function.name)))),
        s"${visible.symbol}${function.name}(${parameters.map(_.text).mkString(", ")})$result", visible,
        function.modifiers.isStatic,
        function.modifiers.isAbstract, function.code, path = StructurePath.find(paths, StructureType.Function, function.name, function.span), parameters = parameters,
        returnsValue = function.returnsValue, isProperty = function.isProperty)
    }
    UmlClass(BeEntityName.fromCodeString(name), name, code, isAbstract = false, attributeMembers, functionMembers, UmlClassOrigin.Program,
      path = path)
  }

  /** `box` as the entry `key` stored as `code`, shown as `name` (the entry's): its members' keys are the name's. */
  def named(box: UmlClass, key: BeEntityName, code: String, shown: Option[String] = None): UmlClass = {
    val name = shown.getOrElse(key.spelling())

    def rekeyed(members: Seq[UmlMember]) = members.map(member => member.copy(key = member.key.copy(className = name)))

    box.copy(sourceKey = key, name = name, code = code, attributes = rekeyed(box.attributes), functions = rekeyed(box.functions))
  }
}
