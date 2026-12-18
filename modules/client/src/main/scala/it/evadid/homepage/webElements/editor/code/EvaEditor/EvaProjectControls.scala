package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.download.{ProjectDownloadButton, ProjectImportDialog}
import it.evadid.workbook.history.AnswerNavigation
import it.evadid.vm.state.ProgrammingState

/** What Eva does with the answer as a whole, at the start of its toolbar's second row, below the language tabs: its
  * history (reset, back, forward, latest; [[historyButtons]]) and the project upload and download ([[transfers]]),
  * all as icons named by their titles.
  */
object EvaProjectControls {
  /** The history and the transfers `config` offers, in one quiet group of icons; the download in `downloadLanguage`. */
  def apply(answer: Var[ProgrammingState], downloadLanguage: Signal[ProgrammingLanguage], environment: EvaEditorEnvironment,
      config: Signal[EvaEditorConfig]): Element =
    div(cls := "eva-editor__project", environment.history.map(historyButtons(_, environment.labels)),
      transfers(answer, downloadLanguage, environment, config))

  /** Reset, back, forward and latest in one group; each restores an earlier answer with the feedback it had
    * ([[AnswerNavigation]]) and is disabled where it has nowhere to go.
    */
  def historyButtons(history: EvaEditorEnvironment.AnswerHistory, labels: EvaEditorLabels): Element = {
    type Choice = AnswerNavigation[ProgrammingState] => Option[AnswerNavigation.Target[ProgrammingState]]

    def entry(icon: UiIcon, label: Signal[String], choose: Choice) =
      button(typ := "button", title <-- label, aria.label <-- label, icon.element,
        disabled <-- history.navigation.map(choose(_).isEmpty).distinct, onClick --> (_ => history.navigate(choose)))

    div(cls := "eva-editor__history", role := "group", aria.label <-- labels.history,
      entry(UiIcon.Reset, labels.reset, _.reset), entry(UiIcon.HistoryBack, labels.historyBack, _.back),
      entry(UiIcon.HistoryForward, labels.historyForward, _.forward), entry(UiIcon.HistoryLatest, labels.historyLatest, _.latest))
  }

  /** The project upload (import) and download of `answer`, each where `config` offers it, here and beside a programming
    * exercise's preview. The download is in `downloadLanguage`, the language shown there, which follows the workbook's
    * programming language (`HomepageControl.programmingLanguage`). An import may depend on the libraries of the starting answer (the exercise's), else on those
    * of `answer`.
    */
  def transfers(answer: Var[ProgrammingState], downloadLanguage: Signal[ProgrammingLanguage], environment: EvaEditorEnvironment, config: Signal[EvaEditorConfig]): Seq[Modifier[HtmlElement]] = {
    def offered(enabled: EvaEditorConfig => Boolean, create: => Element): Modifier[HtmlElement] =
      child.maybe <-- config.map(enabled).distinct.map(Option.when(_)(create))

    Seq(offered(_.projectUpload, ProjectImportDialog.button(answer, environment.startingAnswer.fold(answer.signal.map(_.availableDependencies))(start =>
      Val(start.availableDependencies)), environment.labels.projectImport, environment.labels.stateDialogs, environment.humanLanguage)),
      offered(_.projectDownload, ProjectDownloadButton(answer.signal, downloadLanguage, environment.labels.execution, environment.labels.messages, environment.mode.projectName)))
  }
}
