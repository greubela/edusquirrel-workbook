package it.evadid.vm.structure

import it.evadid.core.datastructures.uml.*
import it.evadid.vm.BeProgram
import it.evadid.vm.code.defining.BeDefineFunction.StaticMethod
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
import it.evadid.vm.editing.{BeFocus, BeProgramStructure}
import it.evadid.vm.naming.BeEntityName

/** The class diagram of a language-neutral program ([[BeProgramStructure]]): a program box with `main`, the
  * functions and the global variables, then one box per class. Each function entry is a [[BeFocus]] the block
  * editor can open.
  */
object BeUmlDiagram {
  /** The program box's name; `main` is its first function. */
  val programBox = "program"
  val mainName = "main"

  private def typed(variable: BeDefineVariable): String = s"${variable.name.spelling()}: ${BeProgramStructure.typeName(variable.variableType)}"

  private def signature(name: String, function: BeDefineFunction): String =
    s"+$name(${function.inputs.map(typed).mkString(", ")})" +
      function.outputs.fold("")(output => ": " + BeProgramStructure.typeName(output.variableType))

  private def functionKey(owner: String, name: String, occurrence: Int) =
    UmlEntityKey(owner, Some(UmlMemberKey(UmlEntityKind.Function, name, occurrence)))

  private def attribute(owner: String, variable: BeDefineVariable, isStatic: Boolean) = UmlMember(
    UmlEntityKey(owner, Some(UmlMemberKey(UmlEntityKind.Attribute, variable.name.spelling(), 0))),
    "+" + typed(variable), UmlVisibility.Public, isStatic, false, "")

  /** Each function entry with its focus, in diagram order. */
  def entries(program: BeProgram): Seq[(UmlEntityKey, BeFocus)] = {
    val main = functionKey(programBox, mainName, 0) -> BeFocus.Main
    val definitions = BeProgramStructure.definitions(program)
    main +: definitions.groupBy(_.owner.fold(programBox)(_.name.spelling())).toSeq.flatMap { (owner, group) =>
      group.foldLeft(Vector.empty[(UmlEntityKey, BeFocus)]) { (done, definition) =>
        val occurrence = done.count(_._1.member.exists(_.name == definition.name)) + (if owner == programBox && definition.name == mainName then 1 else 0)
        done :+ functionKey(owner, definition.name, occurrence) -> BeFocus.Function(definition.path)
      }
    }
  }

  def focus(program: BeProgram, key: UmlEntityKey): Option[BeFocus] = entries(program).collectFirst { case (`key`, focus) => focus }

  def key(program: BeProgram, focus: BeFocus): Option[UmlEntityKey] = entries(program).collectFirst { case (key, `focus`) => key }

  def apply(program: BeProgram): UmlClassDiagram = {
    val keys = entries(program).collect { case (key, BeFocus.Function(path)) => path -> key }.toMap
    val definitions = BeProgramStructure.definitions(program)
    def member(definition: BeProgramStructure.Definition): UmlMember = {
      val function = definition.function
      val kind = function.functionTypeInfo.funcType
      UmlMember(keys(definition.path), signature(definition.name, function), UmlVisibility.Public,
        definition.owner.isEmpty || kind == StaticMethod, false, "")
    }
    val globals = BeProgramStructure.knownVariables(program, BeFocus.Main).map(attribute(programBox, _, true))
    val programClass = UmlClass(BeEntityName.fromUniversalNameInParts(programBox), programBox, "", false, globals,
      UmlMember(functionKey(programBox, mainName, 0), s"+$mainName()", UmlVisibility.Public, true, false, "") +:
        definitions.filter(_.owner.isEmpty).map(member), UmlClassOrigin.Program)
    val classes = BeProgramStructure.classes(program).map { (path, definition) =>
      val name = definition.name.spelling()
      UmlClass(definition.name, name, "", false, definition.attributes.map(attribute(name, _, false)),
        definitions.filter(_.path.parent.contains(path)).map(member), UmlClassOrigin.Program)
    }
    UmlClassDiagram(programClass +: classes)
  }

  /** The program path of a class box, for adding members to it. */
  def classPath(program: BeProgram, className: String): Option[it.evadid.vm.editing.BeNodePath] =
    BeProgramStructure.classes(program).collectFirst { case (path, definition) if definition.name.spelling() == className => path }
}
