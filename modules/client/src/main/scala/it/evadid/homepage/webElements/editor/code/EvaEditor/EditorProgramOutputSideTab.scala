package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.{ProgramRunState, ProgramTraceSource, ProgrammingExecutionPanel}
import it.evadid.vm.conversion.layer.StructurePath

/** The console beside Eva: Run (Stop while running) and Debug (opening the `debug`ger). It runs what was committed, never the keystrokes of an
  * unfinished token; running commits the editor's drafts first, and Run follows `run`, whether what that commit writes
  * can run ([[ProgramRunState]]). The run belongs to the answer, so leaving the tab keeps it. The executed main
  * method's class and method select their definition in the editor (`reveal`); a failed run links to the setting of
  * how to run (`openSettings`). The answer's history and the project transfers sit in Eva's toolbar
  * ([[EvaProjectControls]]).
  */
final class EditorProgramOutputSideTab(environment: EvaEditorEnvironment, trace: ProgramTraceSource, run: Signal[ProgramRunState.Shown],
    reveal: Observer[StructurePath], openSettings: Observer[Unit], debug: Option[ProgrammingExecutionPanel.Debug] = None)
  extends EvaSideTab {
  override val tabKey: String = EditorProgramOutputSideTab.key

  override def caption(context: Any): Signal[String] = environment.labels.outputTab

  override def icon: UiIcon = UiIcon.Console

  override protected def body: Modifier[HtmlElement] =
    ProgrammingExecutionPanel(run, environment.labels.execution, trace, reveal = Some(reveal), openSettings = Some(openSettings),
      debug = debug).getDomElement()
}

object EditorProgramOutputSideTab {
  val key: String = "eva-program-output"
}
