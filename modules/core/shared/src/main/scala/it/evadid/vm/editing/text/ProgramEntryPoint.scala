package it.evadid.vm.editing.text

import it.evadid.vm.naming.SourceNames
import it.evadid.vm.conversion.layer.*

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.snap.SnapScalaModel
import it.evadid.vm.state.ProgrammingStateTextBased

/** Where a program starts, per language: editors open there and previews show only that part, so a large program
  * with several classes is never shown whole. Each language decides it here and nowhere else.
  */
object ProgramEntryPoint {

  enum Java {
    /** The `main` the program starts at ([[starts]]), of class `Main` if that holds one; spans are relative to its
      * class's source.
      */
    case Method(className: BeEntityName, function: FunctionDeclaration)
    /** Without such a method: the main class. */
    case Class(className: BeEntityName)
    /** A program without classes. */
    case Whole
  }

  private val mainClass = BeEntityName.fromCodeString("Main")

  private def named(name: BeEntityName, other: BeEntityName): Boolean = name.universalInterpretation() == other.universalInterpretation()

  /** The program's starts, in source order ([[ProgrammingStateConverter.mainEntries]]: a `static` `main` of a class,
    * `main(String[] args)` first; a `main` that is not static never starts a program): each class holding one with that
    * `main` as the declaration of the class's source an editor edits.
    */
  private def starts(state: ProgrammingStateTextBased): Vector[(BeEntityName, FunctionDeclaration)] =
    if state.associatedLanguage != AppLanguage.Java then Vector.empty
    else ProgrammingStateConverter.mainEntries(state).toOption.toVector.flatten.map(_.path.definitions).flatMap {
      case Vector(StructureDefinition(StructureType.Class, owner, _), main) =>
        val name = BeEntityName.fromCodeString(owner)
        // An unfinished class (an unclosed comment or string) has no start an editor could open.
        state.definedClasses.find((key, code) => named(key, name) && ProgrammingStateConverter.source(code, AppLanguage.Java).balanced).toVector
          .flatMap((key, code) => JavaMethodEditing.discover(code).filter(_.name == owner).flatMap(_.functions)
            .find(StructurePath.functionDefinition(_, AppLanguage.Java) == main).map(key -> _))
      case _ => Vector.empty
    }

  /** The `main` the program starts at (of class `Main` if that holds one, else the first in source order, which runs),
    * else the class `Main`, else the first class by name. A class with a `main` that does not start a program is no
    * entry ([[starts]]).
    */
  def java(state: ProgrammingStateTextBased): Java = {
    val found = starts(state)
    found.find((name, _) => named(name, mainClass)).orElse(found.headOption) match {
      case Some((name, function)) => Java.Method(name, function)
      case None =>
        val classes = state.definedClasses.keys.toSeq.sortBy(_.universalInterpretation())
        classes.find(named(_, mainClass)).orElse(classes.headOption).fold(Java.Whole)(Java.Class(_))
    }
  }

  /** Where a program with module code starts (Python's, Scala's). */
  enum ModuleStart {
    /** The module-level function it starts with: Python's `main`, Scala's first one marked `@main`. */
    case Function(function: FunctionDeclaration)
    /** The static `main` of a class: the one Python's module code calls last (`Main.main()`, a Java class `Main`), or the
      * one of a Scala object that starts a program.
      */
    case Method(className: BeEntityName, function: FunctionDeclaration)
    /** Without one: the module's own code, without its classes. */
    case Module
  }

  /** The function the program starts with ([[ProgrammingStateConverter.mainEntries]]), in Python else the module's `main`
    * although nothing calls it.
    */
  def module(state: ProgrammingStateTextBased): ModuleStart = {
    val language = state.associatedLanguage
    val started = ProgrammingStateConverter.mainEntries(state).toOption.flatMap(_.headOption).map(_.path.definitions)

    def moduleFunction(name: String) = PythonMethodEditing.functions(state.mainScript, language, moduleScope = true).find(_.name == name).map(ModuleStart.Function(_))

    (if language == AppLanguage.Python then moduleFunction(SourceNames.entryFunction) else started.flatMap(_.lastOption).flatMap(start => moduleFunction(start.identifierGiven)))
      .orElse(started.collect {
        case Vector(StructureDefinition(StructureType.Class, owner, _), StructureDefinition(StructureType.Function, SourceNames.entryFunction, _)) => owner
      }.flatMap(owner => state.definedClasses.find((name, _) => named(name, BeEntityName.fromCodeString(owner))))
        .flatMap((name, code) => PythonMethodEditing.functions(code, language, moduleScope = false).find(_.name == SourceNames.entryFunction).map(ModuleStart.Method(name, _))))
      .getOrElse(ModuleStart.Module)
  }

  /** The program's green-flag scripts, or all scripts if none starts with the green flag. */
  def snap(document: SnapScalaModel.Document): SnapScalaModel.Document = {
    def started(script: SnapScalaModel.Script) = script.blocks.headOption.exists {
      case block: SnapScalaModel.Block => block.selector.contains("receiveGo")
      case _ => false
    }

    document.transform { node =>
      if node.element.tag != "scripts" then node
      else {
        val scripts = node.element.elements.collect { case script: SnapScalaModel.Script => script }
        if !scripts.exists(started) then node
        else SnapScalaModel.classify(node.element.copy(children = node.element.children.filter {
          case script: SnapScalaModel.Script => started(script)
          case _ => true
        }))
      }
    }
  }

  /** What a preview shows of a program in `language`: its entry point's source; none for a language whose programs
    * are not text or start nowhere in particular.
    */
  def source(language: AppLanguage.ProgrammingLanguage): Option[ProgrammingStateTextBased => String] = language match {
    case AppLanguage.Java => Some(javaSource)
    case AppLanguage.Python | AppLanguage.Scala => Some(moduleSource)
    case AppLanguage.ArduinoC => Some(arduinoSource)
    case _ => None
  }

  /** The source a preview shows: the entry method or class rather than the whole program. */
  def javaSource(state: ProgrammingStateTextBased): String = java(state) match {
    case Java.Method(name, function) =>
      val code = state.definedClasses(name)
      SourceText.dedent(code.substring(SourceText.indentationStart(code, function.span.start), function.span.end))
    case Java.Class(name) => state.definedClasses(name)
    case Java.Whole => state.moduleTexts.mkString("\n\n")
  }

  /** An Arduino sketch's preview is the whole sketch: its `setup()` and `loop()` run with the globals and functions
    * beside them.
    */
  def arduinoSource(state: ProgrammingStateTextBased): String = state.mainScript

  def moduleSource(state: ProgrammingStateTextBased): String = module(state) match {
    case ModuleStart.Function(function) => function.code
    case ModuleStart.Method(_, function) => SourceText.dedent(function.code)
    case ModuleStart.Module => state.mainScript
  }
}
