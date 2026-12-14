package it.evadid.core.datastructures.user

import upickle.default.*

/** The view of a fractional (structure) code editor, from the smallest fragment to the class diagram of the whole
  * program, as its mode tabs show them.
  */
enum FractionalEditorMode(val persistedName: String) {
  case Function extends FractionalEditorMode("function")
  case Class extends FractionalEditorMode("class")
  case Uml extends FractionalEditorMode("uml")
}

object FractionalEditorMode {
  given ReadWriter[FractionalEditorMode] = readwriter[String].bimap(_.persistedName,
    name => values.find(_.persistedName == name).getOrElse(throw IllegalArgumentException(s"Unknown editor mode: $name")))
}

/** The class diagram of a fractional code editor (its UML mode): whether it lists private members
  * (attributes and methods) and whether its classes offer buttons that add classes and members. The diagram starts
  * compact: public members only, without adding buttons; the editor's settings show the rest.
  */
final case class UmlDisplayConfig(
    shouldShowPrivateMembers: Boolean = false,
    showStructureButtons: Boolean = false
) derives ReadWriter

/** Everything configurable in Eva's Java and Python structure editors: the selected view, the class diagram and
  * whether the editors of fragments show the flowchart gutter. It is part of the user's [[UserConfig]], so it stays
  * the same across exercises and is saved with the profile; Eva's structure editors observe and change it through a
  * view of the page's user (`HomepageControl.structureEditorConfig`), and a language switch keeps it.
  */
final case class FractionalCodeEditorConfig(
    mode: FractionalEditorMode = FractionalEditorMode.Function,
    umlConfig: UmlDisplayConfig = UmlDisplayConfig(),
    showFlowchartGutter: Boolean = true
) derives ReadWriter

object FractionalCodeEditorConfig {
  val Default: FractionalCodeEditorConfig = FractionalCodeEditorConfig()
}
