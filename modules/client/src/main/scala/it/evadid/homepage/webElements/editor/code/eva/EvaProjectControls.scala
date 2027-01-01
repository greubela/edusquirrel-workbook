package it.evadid.homepage.webElements.editor.code.eva

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.worker.WorkerCommands.ConversionAnalysisRequest
import it.evadid.homepage.webElements.basic.HtmlTabbedElement.Availability
import it.evadid.homepage.webElements.download.{ProjectDownloadButton, ProjectImportDialog}
import it.evadid.homepage.control.analysis.ProgramAnalyzer
import it.evadid.core.datastructures.state.Loadable
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGradingLogic

/** What Eva does with the answer as a whole, at the start of its footer, below the editor: its
  * history (reset, back, forward, latest; [[it.evadid.homepage.webElements.editor.AnswerHistory]]) and the project upload and download ([[transfers]]),
  * all as icons named by their titles. A programming exercise's Code row offers the same upload and a download per language
  * ([[lineTransfers]]).
  */
object EvaProjectControls {
  /** The history and the transfers `config` offers, in one quiet group of icons; `download` receives
    * `downloadLanguage`, marked with what downloading changes (`downloadable`).
    */
  def apply(answer: Var[ProgrammingState], downloadLanguage: Signal[ProgrammingLanguage], environment: EvaEditorEnvironment,
      config: Signal[EvaEditorConfig], downloadable: Signal[Availability], download: Observer[ProgrammingLanguage]): Element =
    div(cls := "eva-editor__project", environment.history.map(_.buttons(environment.labels.history)),
      transfers(answer, downloadLanguage, environment, config, downloadable, download))

  /** The project upload (import) and download of `answer` in Eva, each where `config` offers it. The download is in
    * `downloadLanguage`, the language Eva shows, which `download` receives, and marked as `downloadable` says.
    */
  def transfers(answer: Var[ProgrammingState], downloadLanguage: Signal[ProgrammingLanguage], environment: EvaEditorEnvironment, config: Signal[EvaEditorConfig],
      downloadable: Signal[Availability], download: Observer[ProgrammingLanguage]): Seq[Modifier[HtmlElement]] =
    Seq(offered(config, _.projectUpload, upload(answer, environment)),
      offered(config, _.projectDownload, ProjectDownloadButton(downloadLanguage, environment.labels.execution, downloadable, download)))

  /** The download of `answer` in each of `languages` and its upload, as a programming exercise's Code row offers them where
    * `config` does. Each download warns of what it changes, or names why it cannot be written ([[EvaConversionController.downloadOf]]). With `offersDrawing`, a program that draws lines also offers its drawing.
    */
  def lineTransfers(answer: Var[ProgrammingState], languages: Seq[ProgrammingLanguage], environment: EvaEditorEnvironment,
      config: Signal[EvaEditorConfig], downloadAs: Signal[String], offersDrawing: Boolean, analyzer: ProgramAnalyzer = ProgramAnalyzer.shared): Seq[Modifier[HtmlElement]] = {
    lazy val requests = answer.signal.distinct.map(ConversionAnalysisRequest(_, languages, normalize = true))
    lazy val analysis = requests.combineWith(analyzer.conversionStatusOf(requests), environment.labels.conversion)

    def availability(language: ProgrammingLanguage): Signal[Availability] = analysis.map((request, found, texts) =>
      texts.download(EvaConversionController.downloadOf(language, found, request.state))).distinct

    lazy val drawing = if !offersDrawing then Val(None) else analyzer.statusOf(answer.signal.distinct).map {
      case Loadable.Ready(analysis) =>
        analysis.drawing.toOption.flatMap(commands => TurtleGradingLogic.checked(TurtleGraphic(commands)).toOption).filter(_.drawn.nonEmpty)
      case _ => None
    }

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
