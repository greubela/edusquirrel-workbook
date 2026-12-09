package it.evadid.homepage.webElements.editor.config

import com.raquo.laminar.api.L.Var

/** The view of a fractional (structure) code editor, from the smallest fragment to the class diagram of the whole
  * program, as its mode tabs show them.
  */
enum FractionalEditorMode {
  case Function, Class, Uml
}

/** The class diagram of a fractional code editor (its UML mode): whether it lists private members
  * (attributes and methods) and whether its classes offer buttons that add classes and members. The diagram starts
  * compact: public members only, without adding buttons; the editor's settings show the rest.
  */
final case class UmlDisplayConfig(
    shouldShowPrivateMembers: Boolean = false,
    showStructureButtons: Boolean = false
)

/** Everything configurable in the Java and Python structure editors: the selected view, the class diagram and the
  * CodeMirror editors they edit fragments in. Eva keeps it in its configuration Var, so the editors observe and
  * change it through a view of that Var and a language switch keeps it.
  */
final case class FractionalCodeEditorConfig(
    mode: FractionalEditorMode = FractionalEditorMode.Function,
    umlConfig: UmlDisplayConfig = UmlDisplayConfig(),
    codeMirrorConfig: CodeMirrorEditorConfig = CodeMirrorEditorConfig.Default
)

object FractionalCodeEditorConfig {
  val Default: FractionalCodeEditorConfig = FractionalCodeEditorConfig()

  /** Views of one part of the configuration; writing them updates `config`. */
  extension (config: Var[FractionalCodeEditorConfig]) {
    def modeVar: Var[FractionalEditorMode] = config.zoomLazy(_.mode)((current, mode) => current.copy(mode = mode))
    def privateMembersShownVar: Var[Boolean] = config.zoomLazy(_.umlConfig.shouldShowPrivateMembers)((current, shown) =>
      current.copy(umlConfig = current.umlConfig.copy(shouldShowPrivateMembers = shown)))
    def structureButtonsShownVar: Var[Boolean] = config.zoomLazy(_.umlConfig.showStructureButtons)((current, shown) =>
      current.copy(umlConfig = current.umlConfig.copy(showStructureButtons = shown)))
    def codeMirrorConfigVar: Var[CodeMirrorEditorConfig] =
      config.zoomLazy(_.codeMirrorConfig)((current, codeMirror) => current.copy(codeMirrorConfig = codeMirror))
  }
}
