package it.evadid.vm.structure

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.core.datastructures.uml.*
import it.evadid.vm.BeProgram
import it.evadid.vm.code.defining.BeDefineFunction.StaticMethod
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable, BeVisibility}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.printing.EntryFunction
import it.evadid.vm.editing.{BeFocus, BeProgramStructure}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType

/** The class diagram of a language-neutral program ([[BeProgramStructure]]): a program box with `main`, the module
  * functions and the global variables, then one box per class with its attributes, static attributes and methods.
  * Each function entry is a [[BeFocus]] an editor can open.
  *
  * `main` is the program's entry function where it has one (Python's `def main()`); a program without one shows its
  * module code as a `main` of its own. A program started by a class's static `main` (Java's `Main` class) has that
  * class's `main` and shows the program box only for module functions or variables. Types are spelled in `language`
  * where it is Java or Python ([[BeDataType.formatTypeForDisplay]]), otherwise with neutral names; members show their
  * visibility ([[BeVisibility]]). In Java, every `main` shows as the usual `+main(args: String[])`.
  */
object BeUmlDiagram {
  val programBox = "program"
  val mainName = "main"

  private def startOf(program: BeProgram): Option[BeStartProgram] = program.fullProgram match {
    case start: BeStartProgram => Some(start)
    case _ => None
  }

  /** Whether the program's module code is a `main` of its own: it has neither an entry function nor an entry class. */
  private def syntheticMain(program: BeProgram): Boolean =
    startOf(program).forall(start => EntryFunction.of(start).isEmpty && EntryFunction.entryClass(start).isEmpty)

  private def functionKey(owner: String, name: String, occurrence: Int) =
    UmlEntityKey(owner, Some(UmlMemberKey(UmlEntityKind.Function, name, occurrence)))

  /** Each function entry with its focus, in diagram order. */
  def entries(program: BeProgram): Seq[(UmlEntityKey, BeFocus)] = {
    val main = Option.when(syntheticMain(program))(functionKey(programBox, mainName, 0) -> BeFocus.Main).toSeq
    main ++ BeProgramStructure.definitions(program).groupBy(_.owner.fold(programBox)(_.name.spelling())).toSeq.flatMap { (owner, group) =>
      group.foldLeft(Vector.empty[(UmlEntityKey, BeFocus)]) { (done, definition) =>
        done :+ functionKey(owner, definition.name, done.count(_._1.member.exists(_.name == definition.name))) -> BeFocus.Function(definition.path)
      }
    }
  }

  def focus(program: BeProgram, key: UmlEntityKey): Option[BeFocus] = entries(program).collectFirst { case (`key`, focus) => focus }

  def key(program: BeProgram, focus: BeFocus): Option[UmlEntityKey] = entries(program).collectFirst { case (key, `focus`) => key }

  /** The function definition of the entry `key`, the program's own object, by which editors find its source. */
  def definition(program: BeProgram, key: UmlEntityKey): Option[BeDefineFunction] = focus(program, key).flatMap {
    case BeFocus.Function(path) => BeProgramStructure.definitions(program).find(_.path == path).map(_.function)
    case _ => None
  }

  /** The entry of the program's function `definition` (the object itself, not an equal one). */
  def keyOf(program: BeProgram, definition: BeDefineFunction): Option[UmlEntityKey] =
    BeProgramStructure.definitions(program).find(_.function eq definition).flatMap(found => key(program, BeFocus.Function(found.path)))

  def apply(program: BeProgram, language: Option[ProgrammingLanguage] = None): UmlClassDiagram = {
    def typeText(dataType: BeDataType): String = language.filter(Set(Java, Python)).fold(BeProgramStructure.typeName(dataType))(shown =>
      dataType.formatTypeForDisplay.getInLanguage(shown))
    def visibility(of: BeVisibility): UmlVisibility = of match {
      case BeVisibility.Public => UmlVisibility.Public
      case BeVisibility.Protected => UmlVisibility.Protected
      case BeVisibility.Package => UmlVisibility.Package
      case BeVisibility.Private => UmlVisibility.Private
    }
    def typed(variable: BeDefineVariable): String = s"${variable.name.spelling()}: ${typeText(variable.variableType)}"
    def attribute(owner: String, variable: BeDefineVariable, isStatic: Boolean): UmlMember = {
      val shown = visibility(variable.visibility)
      UmlMember(UmlEntityKey(owner, Some(UmlMemberKey(UmlEntityKind.Attribute, variable.name.spelling(), 0))),
        shown.symbol + typed(variable), shown, isStatic, false, "")
    }
    val keys = entries(program).collect { case (key, BeFocus.Function(path)) => path -> key }.toMap
    val definitions = BeProgramStructure.definitions(program)
    def member(definition: BeProgramStructure.Definition): UmlMember = {
      val function = definition.function
      // Java shows any `main` as its usual entry method, whose arguments the program cannot use.
      val javaMain = language.contains(Java) && definition.name == mainName
      val shown = if javaMain then UmlVisibility.Public else visibility(function.visibility)
      val signature = if javaMain then s"$mainName(args: String[])"
        else s"${definition.name}(${function.inputs.map(typed).mkString(", ")})" + function.outputs.fold("")(output => ": " + typeText(output.variableType))
      UmlMember(keys(definition.path), shown.symbol + signature, shown,
        javaMain || definition.owner.isEmpty || function.functionTypeInfo.funcType == StaticMethod, false, "")
    }
    val main = Option.when(syntheticMain(program))(UmlMember(functionKey(programBox, mainName, 0),
      if language.contains(Java) then s"+$mainName(args: String[])" else s"+$mainName()", UmlVisibility.Public, true, false, "")).toSeq
    val globals = BeProgramStructure.knownVariables(program, BeFocus.Main).map(attribute(programBox, _, true))
    val moduleFunctions = definitions.filter(_.owner.isEmpty).map(member)
    val programClass = Option.when(main.nonEmpty || globals.nonEmpty || moduleFunctions.nonEmpty)(UmlClass(
      BeEntityName.fromUniversalNameInParts(programBox), programBox, "", false, globals, main ++ moduleFunctions, UmlClassOrigin.Program))
    val classes = BeProgramStructure.classes(program).map { (path, definition) =>
      val name = definition.name.spelling()
      UmlClass(definition.name, name, "", false,
        definition.staticAttributes.map(attribute(name, _, true)) ++ definition.attributes.map(attribute(name, _, false)),
        definitions.filter(_.path.parent.contains(path)).map(member), UmlClassOrigin.Program)
    }
    UmlClassDiagram(programClass.toSeq ++ classes)
  }

  /** The program path of a class box, for adding members to it. */
  def classPath(program: BeProgram, className: String): Option[it.evadid.vm.editing.BeNodePath] =
    BeProgramStructure.classes(program).collectFirst { case (path, definition) if definition.name.spelling() == className => path }
}
