package it.evadid.homepage.webElements.editor.code.eva

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import it.evadid.core.datastructures.state.LoadableSignals
import it.evadid.homepage.control.singletons.PageWorkers
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.worker.WorkerCommands.ConversionAnalysisRequest
import it.evadid.homepage.webElements.basic.HtmlTabbedElement.Availability
import it.evadid.homepage.webElements.download.{ProjectDownloadButton, ProjectImportDialog}
import it.evadid.workbook.interactions.programming.forms.ProgramForms
import it.evadid.core.datastructures.state.Loadable
import it.evadid.vm.execution.ProgramRunRequest
import it.evadid.vm.state.ProgrammingState

/** What Eva does with the answer as a whole, at the start of its footer, below the editor: its
  * history (reset, back, forward, latest; [[it.evadid.homepage.webElements.editor.AnswerHistory]]) and the project upload and download ([[transfers]]),
  * all as icons named by their titles. A programming exercise's Code row offers the same upload and a download per language
  * ([[lineTransfers]]).
  */
object EvaProjectControls {
  /** The history and the transfers `config` offers, in one quiet group of icons; `download` receives `downloadLanguage`. */
  def apply(answer: Var[ProgrammingState], downloadLanguage: Signal[ProgrammingLanguage], environment: EvaEditorEnvironment,
      config: Signal[EvaEditorConfig], download: Observer[ProgrammingLanguage]): Element =
    div(cls := "eva-editor__project", environment.history.map(_.buttons(environment.labels.history)),
      transfers(answer, downloadLanguage, environment, config, download))

  /** The project upload (import) and download of `answer` in Eva, each where `config` offers it. The download is in
    * `downloadLanguage`, the language Eva shows, which `download` receives.
    */
  def transfers(answer: Var[ProgrammingState], downloadLanguage: Signal[ProgrammingLanguage], environment: EvaEditorEnvironment, config: Signal[EvaEditorConfig],
      download: Observer[ProgrammingLanguage]): Seq[Modifier[HtmlElement]] =
    Seq(offered(config, _.projectUpload, upload(answer, environment)),
      offered(config, _.projectDownload, ProjectDownloadButton(downloadLanguage, environment.labels.execution, download)))

  /** The download of `answer` in each of `languages` and its upload, as a programming exercise's Code row offers them where
    * `config` does. Each download warns of what converting the answer to its language changes, or names why it cannot be
    * written (the analysis Eva's language tabs follow, [[EvaConversionController.targetOf]]; in the answer's own language
    * its syntax errors); while that is analysed, a click tries the download, which reports its own failure. With `offersDrawing`, a program that
    * draws lines when run as `run` asks also offers its drawing.
    */
  def lineTransfers(answer: Var[ProgrammingState], languages: Seq[ProgrammingLanguage], environment: EvaEditorEnvironment,
      config: Signal[EvaEditorConfig], downloadAs: Signal[String], offersDrawing: Boolean,
      run: ProgramRunRequest = ProgramRunRequest(), forms: ProgramForms = PageWorkers.programForms): Seq[Modifier[HtmlElement]] = {
    lazy val analysis = LoadableSignals.latestOf(answer.signal.distinct.map(ConversionAnalysisRequest(_, languages)))(forms.conversion)

    def availability(language: ProgrammingLanguage): Signal[Availability] =
      analysis.combineWith(answer.signal.map(_.associatedLanguages).distinct, environment.labels.conversion, environment.labels.downloadFailed).map { (found, current, texts, failed) =>
        (EvaConversionController.targetOf(language, found, current), found) match {
          case (_, Loadable.Ready(analysis)) if current(language) && analysis.unreadable.nonEmpty =>
            Availability.Disabled(texts.blockedBy(analysis.unreadable, s"$failed:"))
          case (Loadable.Pending, _) => Availability.Available
          case (target, _) => texts.availability(target)
        }
      }.distinct

    lazy val drawing = if !offersDrawing then Val(None) else LoadableSignals.latestOf(answer.signal.distinct)(forms.drawing(_, run))
      .map(_.toOption.flatMap(_.toOption).filter(_.lines.nonEmpty))

    Seq(offered(config, _.projectDownload, ProjectDownloadButton.perLanguage(answer.signal, languages, availability, environment.labels.execution.download,
      downloadAs, environment.labels.messages, environment.mode.projectName, drawing)),
      offered(config, _.projectUpload, upload(answer, environment)))
  }

  /** The import; it may depend on the libraries of the starting answer (the exercise's), else on those of `answer`. */
  private def upload(answer: Var[ProgrammingState], environment: EvaEditorEnvironment): Element =
    ProjectImportDialog.button(answer, environment.startingAnswer.fold(answer.signal.map(_.availableDependencies))(start =>
      Val(start.availableDependencies)), environment.labels.projectImport, environment.labels.stateDialogs, environment.labels.conversion, environment.humanLanguage)

  private def offered(config: Signal[EvaEditorConfig], enabled: EvaEditorConfig => Boolean, create: => Element): Modifier[HtmlElement] =
    child.maybe <-- config.map(enabled).distinct.map(Option.when(_)(create))
}
