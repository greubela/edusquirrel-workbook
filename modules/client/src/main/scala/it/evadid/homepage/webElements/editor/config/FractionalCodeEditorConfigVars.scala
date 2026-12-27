package it.evadid.homepage.webElements.editor.config

import com.raquo.laminar.api.L.Var
import it.evadid.vm.execution.ProgramEngine
import it.evadid.workbook.session.user.{FractionalCodeEditorConfig, FractionalEditorMode}

/** Views of one part of a [[FractionalCodeEditorConfig]] Var; writing them updates the configuration. */
object FractionalCodeEditorConfigVars {
  extension (config: Var[FractionalCodeEditorConfig]) {
    def modeVar: Var[FractionalEditorMode] = config.zoomLazy(_.mode)((current, mode) => current.copy(mode = mode))
    def privateMembersShownVar: Var[Boolean] = config.zoomLazy(_.umlConfig.shouldShowPrivateMembers)((current, shown) =>
      current.copy(umlConfig = current.umlConfig.copy(shouldShowPrivateMembers = shown)))
    def structureButtonsShownVar: Var[Boolean] = config.zoomLazy(_.umlConfig.showStructureButtons)((current, shown) =>
      current.copy(umlConfig = current.umlConfig.copy(showStructureButtons = shown)))
    def runnerVar: Var[ProgramEngine] = config.zoomLazy(_.runner)((current, runner) => current.copy(runner = runner))
    def flowchartShownVar: Var[Boolean] =
      config.zoomLazy(_.showFlowchartGutter)((current, shown) => current.copy(showFlowchartGutter = shown))
    def silentWarningsShownVar: Var[Boolean] =
      config.zoomLazy(_.showSilentWarnings)((current, shown) => current.copy(showSilentWarnings = shown))
    /** The CodeMirror configuration of the fragment editors: the default one with the configured flowchart gutter. */
    def codeMirrorConfigVar: Var[CodeMirrorEditorConfig] =
      config.zoomLazy(current => CodeMirrorEditorConfig.Default.copy(showFlowchartGutter = current.showFlowchartGutter))(
        (current, codeMirror) => current.copy(showFlowchartGutter = codeMirror.showFlowchartGutter))
  }
}
