package it.evadid.vm.editing

import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.{JavaMethodDeclaration, PythonFunctionDeclaration, SourceText}
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateJavaStructured, ProgrammingStatePythonStructured}

/** Where a program starts, per language: editors open there and previews show only that part, so a large program
  * with several classes is never shown whole. Each language decides it here and nowhere else.
  */
object ProgramEntryPoint {

  enum Java {
    /** The program's only `static void main(String[])` (of class `Main`, if there is one). */
    case Method(className: BeEntityName, function: JavaMethodDeclaration)
    /** Without such a method: the main class. */
    case Class(className: BeEntityName)
    /** A program without classes. */
    case Whole
  }

  private val mainClass = BeEntityName.fromCodeString("Main")

  private def named(name: BeEntityName, other: BeEntityName): Boolean = name.universalInterpretation() == other.universalInterpretation()

  /** The `main` method, else the class `Main`, else the class declaring a `main` method, else the first class. */
  def java(state: ProgrammingStateJavaStructured): Java = {
    val classes = state.definedClasses.toSeq.sortBy(_._1.universalInterpretation())
    val candidates = classes.filter((name, _) => named(name, mainClass)) match {
      case Seq() => classes
      case main => main
    }
    candidates.flatMap((name, text) => JavaMethodEditing.initialMethod(text, requirePublicMain = false).map(Java.Method(name, _))) match {
      case Seq(method) => method
      case _ => classes.find((name, _) => named(name, mainClass))
        .orElse(classes.find((_, text) => JavaMethodEditing.discover(text).exists(_.functions.exists(_.name == "main"))))
        .orElse(classes.headOption)
        .fold(Java.Whole)((name, _) => Java.Class(name))
    }
  }

  enum Python {
    /** The module-level `main` function. */
    case Function(function: PythonFunctionDeclaration)
    /** The static `main` of the class whose `main` the module's code calls last (`Main.main()`, a Java class `Main`). */
    case Method(className: BeEntityName, function: PythonFunctionDeclaration)
    /** Without one: the module's own code, without its classes. */
    case Module
  }

  private val ClassStart = "([A-Za-z_][A-Za-z0-9_]*)\\.main\\(\\)".r

  def python(state: ProgrammingStatePythonStructured): Python =
    PythonMethodEditing.functions(state.mainScript, moduleScope = true).find(_.name == "main").map(Python.Function(_))
      .orElse(state.mainScript.linesIterator.map(_.trim).filterNot(line => line.isEmpty || line.startsWith("#") ||
          line.startsWith("import ") || line.startsWith("from ")).toSeq.lastOption.collect { case ClassStart(owner) => owner }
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
  def javaSource(state: ProgrammingStateJavaStructured): String = java(state) match {
    case Java.Method(name, function) =>
      val code = state.definedClasses(name)
      SourceText.dedent(code.substring(SourceText.indentationStart(code, function.span.start), function.span.end))
    case Java.Class(name) => state.definedClasses(name)
    case Java.Whole => state.toString
  }

  def pythonSource(state: ProgrammingStatePythonStructured): String = python(state) match {
    case Python.Function(function) => function.code
    case Python.Method(_, function) => SourceText.dedent(function.code)
    case Python.Module => state.mainScript
  }
}
