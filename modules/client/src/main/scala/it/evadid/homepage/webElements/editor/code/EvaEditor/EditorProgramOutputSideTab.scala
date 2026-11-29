package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.HtmlTabElement
import it.evadid.homepage.webElements.download.ProjectDownloadButton
import it.evadid.homepage.webElements.editor.code.program.ProgrammingExecutionPanel
import it.evadid.workbook.interactions.programming.state.ProgrammingState

/** The console beside Eva, with Run, Stop and the project download. It runs what was committed, never the
  * keystrokes of an unfinished token; leaving the tab stops a run and releases its runner.
  */
final class EditorProgramOutputSideTab(answer: Signal[ProgrammingState], environment: EvaEditorEnvironment) extends HtmlTabElement[Any] {
  override val tabKey: String = "eva-program-output"
  override def caption(context: Any): Signal[String] = environment.labels.outputTab

  override def content(context: Any): HtmlAppElement =
    ProgrammingExecutionPanel(answer, environment.programming, environment.labels.execution,
      actions = Seq(ProjectDownloadButton(answer, environment.labels.execution, environment.projectName)))
}
