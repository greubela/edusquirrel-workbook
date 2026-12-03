package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.download.ProjectDownloadButton
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.{ProgramTraceSource, ProgrammingExecutionPanel}
import it.evadid.workbook.interactions.programming.state.ProgrammingState

/** The console beside Eva, with Run, Stop, project download and reset. It runs what was committed, never the
  * keystrokes of an unfinished token; running commits the editor's drafts first, and Run warns (`runWarning`) while
  * that commit would rewrite code. The run belongs to the answer, so leaving the tab keeps it.
  */
final class EditorProgramOutputSideTab(answer: Signal[ProgrammingState], environment: EvaEditorEnvironment, trace: ProgramTraceSource,
    runWarning: Signal[Option[String]] = Val(None)) extends EvaSideTab {
  override val tabKey: String = EditorProgramOutputSideTab.key
  override def caption(context: Any): Signal[String] = environment.labels.outputTab
  override def icon: UiIcon = UiIcon.Console

  override protected def body: Modifier[HtmlElement] =
    ProgrammingExecutionPanel(answer, environment.labels.execution, trace, runWarning = runWarning,
      actions = Seq(ProjectDownloadButton(answer, environment.labels.execution, environment.humanLanguage, environment.projectName)) ++
        environment.resetToDefault.toSeq.map(reset => button(typ := "button", title <-- environment.labels.reset,
          UiIcon.Reset.element, span(child.text <-- environment.labels.reset), onClick --> (_ => reset())))).getDomElement()
}

object EditorProgramOutputSideTab {
  val key: String = "eva-program-output"
}
