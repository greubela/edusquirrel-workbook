package it.evadid.vm.editing.text

import it.evadid.vm.conversion.layer.*

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.{ParsedProgram, ProgrammingStateConverter}
import it.evadid.vm.conversion.javacode.MoveMainMethodsToGlobalCode
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.{SourceText}
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation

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

  /** The program's starts, in source order, read from its Parsed tree as reading and [[ProgrammingStateConverter.mainEntries]]
    * read them ([[MoveMainMethodsToGlobalCode.starts]]: a `static` `main` of a class, `main(String[] args)` first; a `main`
    * that is not static never starts a program): each class holding one with that `main` as the declaration of the
    * class's source an editor edits.
    */
  private def starts(state: ProgrammingStateInternalRepresentation): Vector[(BeEntityName, FunctionDeclaration)] = state.parsed match {
    case ParsedProgram.Java(read) => MoveMainMethodsToGlobalCode[Parsed](read.texts).starts(read.program).flatMap { (owner, method) =>
      val name = BeEntityName.fromCodeString(owner.name)
      val text = method.span.text(read.textOf(method))
      // An unfinished class (an unclosed comment or string) has no start an editor could open.
      state.definedClasses.find((key, code) => named(key, name) && ProgrammingStateConverter.source(code, AppLanguage.Java).balanced).toVector
        .flatMap((key, code) => JavaMethodEditing.discover(code).filter(_.name == owner.name).flatMap(_.functions).find(_.code == text).map(key -> _))
    }
    case _ => Vector.empty
  }

  /** The `main` the program starts at (of class `Main` if that holds one, else the first in source order, which runs),
    * else the class `Main`, else the first class by name. A class with a `main` that does not start a program is no
    * entry ([[starts]]).
    */
  def java(state: ProgrammingStateInternalRepresentation): Java = {
    val found = starts(state)
    found.find((name, _) => named(name, mainClass)).orElse(found.headOption) match {
      case Some((name, function)) => Java.Method(name, function)
      case None =>
        val classes = state.definedClasses.keys.toSeq.sortBy(_.universalInterpretation())
        classes.find(named(_, mainClass)).orElse(classes.headOption).fold(Java.Whole)(Java.Class(_))
    }
  }

  enum Python {
    /** The module-level `main` function. */
    case Function(function: FunctionDeclaration)
    /** The static `main` of the class whose `main` the module's code calls last (`Main.main()`, a Java class `Main`). */
    case Method(className: BeEntityName, function: FunctionDeclaration)
    /** Without one: the module's own code, without its classes. */
    case Module
  }

  /** The class whose `main` the module code starts (`Main.main()`, also behind a main guard): the program's main method
    * ([[ProgrammingStateConverter.mainEntries]]) when a class holds it.
    */
  private def startedClass(state: ProgrammingStateInternalRepresentation): Option[String] =
    ProgrammingStateConverter.mainEntries(state.raw).toOption.flatMap(_.headOption).map(_.path.definitions).collect {
      case Vector(StructureDefinition(StructureType.Class, owner, _), StructureDefinition(StructureType.Function, "main", _)) => owner
    }

  def python(state: ProgrammingStateInternalRepresentation): Python =
    PythonMethodEditing.functions(state.mainScript, moduleScope = true).find(_.name == "main").map(Python.Function(_))
      .orElse(startedClass(state)
        .flatMap(owner => state.definedClasses.find((name, _) => named(name, BeEntityName.fromCodeString(owner))))
        .flatMap((name, code) => PythonMethodEditing.functions(code, moduleScope = false).find(_.name == "main").map(Python.Method(name, _))))
      .getOrElse(Python.Module)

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

  /** The source a preview shows: the entry method or class rather than the whole program. */
  def javaSource(state: ProgrammingStateInternalRepresentation): String = java(state) match {
    case Java.Method(name, function) =>
      val code = state.definedClasses(name)
      SourceText.dedent(code.substring(SourceText.indentationStart(code, function.span.start), function.span.end))
    case Java.Class(name) => state.definedClasses(name)
    case Java.Whole => state.toString
  }

  def pythonSource(state: ProgrammingStateInternalRepresentation): String = python(state) match {
    case Python.Function(function) => function.code
    case Python.Method(_, function) => SourceText.dedent(function.code)
    case Python.Module => state.mainScript
  }
}
