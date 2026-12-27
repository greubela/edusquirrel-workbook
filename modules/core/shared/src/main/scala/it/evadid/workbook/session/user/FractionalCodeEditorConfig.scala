package it.evadid.workbook.session.user

import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.annotation.AnnotationFormat
import upickle.default.*
import upickle.implicits.key

/** The view of a fractional (structure) code editor, as its mode tabs show them: the code of one class (Python: its
  * module), focused on a function, or the class diagram of the whole program.
  */
enum FractionalEditorMode derives ReadWriter {
  @key("class") case Class
  @key("uml") case Uml
}

/** How Eva runs a program (its single Run and the green flags): statically, by Eva's own interpreter, or in Pyodide. */
enum ProgramRunner derives ReadWriter {
  @key("static") case Static
  @key("pyodide") case Pyodide
}

object ProgramRunner {
  /** The annotation format a `runner` runs the program as. */
  def format(runner: ProgramRunner): AnnotationFormat[ProgrammingState, ?] = runner match {
    case Static => AnnotationFormat.ProgramRunFormat
    case Pyodide => AnnotationFormat.PyodideTraceFormat
  }

  /** The runner running the program as `format`, none for a format that is not a console run's. */
  def of(format: AnnotationFormat[?, ?]): Option[ProgramRunner] = values.find(runner => this.format(runner) == format)
}

/** The class diagram of a fractional code editor (its UML mode): whether it lists private members
  * (attributes and methods) and whether its classes offer buttons that add classes and members. The diagram starts
  * compact: public members only, without adding buttons; the user's settings page shows the rest.
  */
final case class UmlDisplayConfig(
    shouldShowPrivateMembers: Boolean = false,
    showStructureButtons: Boolean = false
) derives ReadWriter

/** Everything configurable in Eva's Java and Python structure editors: the selected view, the class diagram,
  * whether the editors of fragments show the flowchart gutter and whether their gutter warns of silent behavior
  * differences too (`showSilentWarnings`, [[it.evadid.vm.conversion.layer.BehaviorDifference.silent]]; by default only
  * of the others); and how Eva runs programs (`runner`), a setting of Eva
  * itself that stays across exercises alike. It is part of the user's [[UserConfig]], so it stays
  * the same across exercises and is saved with the profile; Eva's structure editors observe and change it through a
  * view of the page's user (`HomepageControl.structureEditorConfig`), and a language switch keeps it.
  */
final case class FractionalCodeEditorConfig(
    mode: FractionalEditorMode = FractionalEditorMode.Class,
    umlConfig: UmlDisplayConfig = UmlDisplayConfig(),
    showFlowchartGutter: Boolean = true,
    runner: ProgramRunner = ProgramRunner.Static,
    showSilentWarnings: Boolean = false
) derives ReadWriter

object FractionalCodeEditorConfig {
  val Default: FractionalCodeEditorConfig = FractionalCodeEditorConfig()
}
