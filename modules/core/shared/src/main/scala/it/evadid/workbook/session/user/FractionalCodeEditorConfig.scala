package it.evadid.workbook.session.user

import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.execution.ProgramEngine
import upickle.default.*
import upickle.implicits.key

/** The view of a fractional (structure) code editor, as its mode tabs show them: the code of one class (Python: its
  * module), focused on a function, or the class diagram of the whole program.
  */
enum FractionalEditorMode derives ReadWriter {
  @key("class") case Class
  @key("uml") case Uml
}

/** The class diagram of a fractional code editor (its UML mode): whether it lists private members
  * (attributes and methods) and whether its classes offer buttons that add classes and members. The diagram starts
  * compact: public members only, without adding buttons; the user's settings page shows the rest. Of the
  * libraries it shows what the program uses, and the unused commands too of those the user opened (`showUnusedDetails`).
  */
final case class UmlDisplayConfig(
    shouldShowPrivateMembers: Boolean = false,
    showStructureButtons: Boolean = false,
    showUnusedDetails: Set[BeDependency] = Set.empty
) derives ReadWriter

/** Everything configurable in Eva's Java and Python structure editors: the selected view, the class diagram,
  * whether the editors of fragments show the flowchart gutter and whether their gutter warns of silent behavior
  * differences too (`showSilentWarnings`, [[it.evadid.vm.conversion.layer.BehaviorDifference.silent]]; by default only
  * of the others); and the engine the user prefers for their own runs (`runner`: Run, the green flags and the run after a
  * change, [[it.evadid.workbook.abstractions.ExecutionContextInformation.preferredEngine]]), a setting of Eva
  * itself that stays across exercises alike. It is part of the user's [[UserConfig]], so it stays
  * the same across exercises and is saved with the profile; Eva's structure editors observe and change it through a
  * view of the page's user (`HomepageControl.structureEditorConfig`), and a language switch keeps it.
  */
final case class FractionalCodeEditorConfig(
    mode: FractionalEditorMode = FractionalEditorMode.Class,
    umlConfig: UmlDisplayConfig = UmlDisplayConfig(),
    showFlowchartGutter: Boolean = true,
    runner: ProgramEngine = ProgramEngine.Static,
    showSilentWarnings: Boolean = false
) derives ReadWriter

object FractionalCodeEditorConfig {
  val Default: FractionalCodeEditorConfig = FractionalCodeEditorConfig()
}
