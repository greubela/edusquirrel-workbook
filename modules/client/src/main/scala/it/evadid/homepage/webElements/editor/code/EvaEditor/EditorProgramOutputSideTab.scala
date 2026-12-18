package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.download.{ProjectDownloadButton, ProjectImportDialog}
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.{ProgramRunState, ProgramTraceSource, ProgrammingExecutionPanel}
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.workbook.history.AnswerNavigation
import it.evadid.vm.state.ProgrammingState

/** The console beside Eva, with project download and import, Run (Stop while running), Debug (opening the `debug`ger)
  * and the answer's
  * history (reset, back, forward, latest). It runs what was committed, never
  * the keystrokes of an unfinished token; running commits the editor's drafts first, and Run follows `run`, whether what
  * that commit writes can run ([[ProgramRunState]]). The run belongs to the answer, so leaving the tab keeps it. An
  * import ([[ProjectImportDialog]]) replaces the answer. The executed main method's class and method select their
  * definition in the editor (`reveal`).
  */
final class EditorProgramOutputSideTab(answer: Var[ProgrammingState], environment: EvaEditorEnvironment, config: Signal[EvaEditorConfig],
    trace: ProgramTraceSource, run: Signal[ProgramRunState], reveal: Observer[StructurePath],
    debug: Option[ProgrammingExecutionPanel.Debug] = None) extends EvaSideTab {
  override val tabKey: String = EditorProgramOutputSideTab.key

  override def caption(context: Any): Signal[String] = environment.labels.outputTab

  override def icon: UiIcon = UiIcon.Console

  /** Reset, back, forward and latest in one row, icons named by their titles; each restores an earlier answer with
    * the feedback it had ([[it.evadid.workbook.history.AnswerNavigation]]) and is disabled where it has nowhere to go.
    */
  private def historyButtons(history: EvaEditorEnvironment.AnswerHistory): Element = {
    type Choice = AnswerNavigation[ProgrammingState] => Option[AnswerNavigation.Target[ProgrammingState]]

    def entry(icon: UiIcon, label: Signal[String], choose: Choice) =
      button(typ := "button", title <-- label, aria.label <-- label, icon.element,
        disabled <-- history.navigation.map(choose(_).isEmpty).distinct, onClick --> (_ => history.navigate(choose)))

    val labels = environment.labels
    div(cls := "eva-editor__history", role := "group", aria.label <-- labels.history,
      entry(UiIcon.Reset, labels.reset, _.reset), entry(UiIcon.HistoryBack, labels.historyBack, _.back),
      entry(UiIcon.HistoryForward, labels.historyForward, _.forward), entry(UiIcon.HistoryLatest, labels.historyLatest, _.latest))
  }

  override protected def body: Modifier[HtmlElement] =
    ProgrammingExecutionPanel(run, environment.labels.execution, trace,
      transfers = EditorProgramOutputSideTab.transfers(answer, environment, config),
      actions = environment.history.toSeq.map(historyButtons),
      reveal = Some(reveal), debug = debug).getDomElement()
}

object EditorProgramOutputSideTab {
  val key: String = "eva-program-output"

  /** The project upload (import) and download of `answer`, each where `config` offers it, here and beside a programming
    * exercise's preview. An import may depend on the libraries of the starting answer (the exercise's), else on those
    * of `answer`.
    */
  def transfers(answer: Var[ProgrammingState], environment: EvaEditorEnvironment, config: Signal[EvaEditorConfig]): Seq[Modifier[HtmlElement]] = {
    def offered(enabled: EvaEditorConfig => Boolean, create: => Element): Modifier[HtmlElement] =
      child.maybe <-- config.map(enabled).distinct.map(Option.when(_)(create))

    Seq(offered(_.projectUpload, ProjectImportDialog.button(answer, environment.startingAnswer.fold(answer.signal.map(_.availableDependencies))(start =>
      Val(start.availableDependencies)), environment.labels.projectImport, environment.labels.stateDialogs, environment.humanLanguage)),
      offered(_.projectDownload, ProjectDownloadButton(answer.signal, environment.labels.execution, environment.humanLanguage, environment.mode.projectName)))
  }
}
