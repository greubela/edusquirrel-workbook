package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.download.{ProjectDownloadButton, ProjectImportDialog}
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.{ProgramRunState, ProgramTraceSource, ProgrammingExecutionPanel}
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.workbook.interactions.programming.state.ProgrammingState

/** The console beside Eva, with project download and import, Run (Stop while running), Debug and reset. It runs what was committed, never
  * the keystrokes of an unfinished token; running commits the editor's drafts first, and Run follows `run`, whether what
  * that commit writes can run ([[ProgramRunState]]). The run belongs to the answer, so leaving the tab keeps it. An
  * import ([[ProjectImportDialog]]) replaces the answer. The executed main method's class and method select their
  * definition in the editor (`reveal`).
  */
final class EditorProgramOutputSideTab(answer: Var[ProgrammingState], environment: EvaEditorEnvironment, trace: ProgramTraceSource,
    run: Signal[ProgramRunState], reveal: Observer[StructurePath]) extends EvaSideTab {
  override val tabKey: String = EditorProgramOutputSideTab.key
  override def caption(context: Any): Signal[String] = environment.labels.outputTab
  override def icon: UiIcon = UiIcon.Console

  override protected def body: Modifier[HtmlElement] =
    ProgrammingExecutionPanel(run, environment.labels.execution, trace,
      transfers = Seq(ProjectDownloadButton(answer.signal, environment.labels.execution, environment.humanLanguage, environment.mode.projectName),
        ProjectImportDialog.button(answer, environment.startingAnswer.fold(answer.signal.map(_.availableDependencies))(start =>
          Val(start.availableDependencies)), environment.labels.projectImport, environment.labels.stateDialogs, environment.humanLanguage)),
      actions = environment.resetToDefault.toSeq.map(reset => button(typ := "button", title <-- environment.labels.reset,
          UiIcon.Reset.element, span(child.text <-- environment.labels.reset), onClick --> (_ => reset()))),
      reveal = Some(reveal)).getDomElement()
}

object EditorProgramOutputSideTab {
  val key: String = "eva-program-output"
}
