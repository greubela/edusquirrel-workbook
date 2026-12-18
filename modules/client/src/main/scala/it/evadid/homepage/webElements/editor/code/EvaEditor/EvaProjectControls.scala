package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.homepage.webElements.download.{ProjectDownloadButton, ProjectImportDialog}
import it.evadid.vm.state.ProgrammingState

/** What Eva does with the answer as a whole, at the start of its toolbar's second row, below the language tabs: its
  * history (reset, back, forward, latest; [[it.evadid.homepage.webElements.editor.AnswerHistory]]) and the project upload and download ([[transfers]]),
  * all as icons named by their titles.
  */
object EvaProjectControls {
  /** The history and the transfers `config` offers, in one quiet group of icons; the download in `downloadLanguage`. */
  def apply(answer: Var[ProgrammingState], downloadLanguage: Signal[ProgrammingLanguage], environment: EvaEditorEnvironment,
      config: Signal[EvaEditorConfig]): Element =
    div(cls := "eva-editor__project", environment.history.map(_.buttons(environment.labels.history)),
      transfers(answer, downloadLanguage, environment, config))

  /** The project upload (import) and download of `answer`, each where `config` offers it, here and beside a programming
    * exercise's preview. The download is in `downloadLanguage`, the language shown there, which follows the workbook's
    * programming language (`HomepageControl.programmingLanguage`). An import may depend on the libraries of the starting answer (the exercise's), else on those
    * of `answer`.
    */
  def transfers(answer: Var[ProgrammingState], downloadLanguage: Signal[ProgrammingLanguage], environment: EvaEditorEnvironment, config: Signal[EvaEditorConfig]): Seq[Modifier[HtmlElement]] = {
    def offered(enabled: EvaEditorConfig => Boolean, create: => Element): Modifier[HtmlElement] =
      child.maybe <-- config.map(enabled).distinct.map(Option.when(_)(create))

    Seq(offered(_.projectUpload, ProjectImportDialog.button(answer, environment.startingAnswer.fold(answer.signal.map(_.availableDependencies))(start =>
      Val(start.availableDependencies)), environment.labels.projectImport, environment.labels.stateDialogs, environment.labels.conversion, environment.humanLanguage)),
      offered(_.projectDownload, ProjectDownloadButton(answer.signal, downloadLanguage, environment.labels.execution, environment.labels.messages, environment.mode.projectName)))
  }
}
