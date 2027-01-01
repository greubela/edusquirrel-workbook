package it.evadid.homepage.webElements.editor.code.eva

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.worker.WorkerCommands.ConversionAnalysisRequest
import it.evadid.homepage.webElements.basic.HtmlTabbedElement.Availability
import it.evadid.homepage.webElements.download.{ProjectDownloadButton, ProjectImportDialog}
import it.evadid.homepage.control.analysis.ProgramAnalyzer
import it.evadid.core.datastructures.state.Loadable
import it.evadid.vm.conversion.ProgramDownload
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGradingLogic

/** What Eva does with the answer as a whole, at the start of its footer, below the editor: its
  * history (reset, back, forward, latest; [[it.evadid.homepage.webElements.editor.AnswerHistory]]) and the project upload and download ([[transfers]]),
  * all as icons named by their titles. A programming exercise's Code row offers the same upload and a download per language
  * ([[lineTransfers]]).
  */
object EvaProjectControls {
  /** The history and the transfers `config` offers, in one quiet group of icons; the download in `downloadLanguage`. */
  def apply(answer: Var[ProgrammingState], downloadLanguage: Signal[ProgrammingLanguage], environment: EvaEditorEnvironment,
      config: Signal[EvaEditorConfig]): Element =
    div(cls := "eva-editor__project", environment.history.map(_.buttons(environment.labels.history)),
      transfers(answer, downloadLanguage, environment, config))

  /** The project upload (import) and download of `answer` in Eva, each where `config` offers it. The download is in
    * `downloadLanguage`, the language Eva shows, and warns as each of [[lineTransfers]] does.
    */
  def transfers(answer: Var[ProgrammingState], downloadLanguage: Signal[ProgrammingLanguage], environment: EvaEditorEnvironment, config: Signal[EvaEditorConfig],
      analyzer: ProgramAnalyzer = ProgramAnalyzer.shared): Seq[Modifier[HtmlElement]] =
    Seq(offered(config, _.projectUpload, upload(answer, environment)),
      offered(config, _.projectDownload, ProjectDownloadButton(answer.signal, downloadLanguage,
        downloads(answer.signal, downloadLanguage.map(Seq(_)), environment, analyzer).combineWith(downloadLanguage).map(_(_)).distinct, environment.labels.execution, environment.labels.messages, environment.mode.projectName)))

  /** The download of `answer` in each of `languages` and its upload, as a programming exercise's Code row offers them where
    * `config` does. Each download warns of what it changes, or names why it cannot be written ([[downloads]]). With `offersDrawing`, a program that draws lines also offers its drawing.
    */
  def lineTransfers(answer: Var[ProgrammingState], languages: Seq[ProgrammingLanguage], environment: EvaEditorEnvironment,
      config: Signal[EvaEditorConfig], downloadAs: Signal[String], offersDrawing: Boolean, analyzer: ProgramAnalyzer = ProgramAnalyzer.shared): Seq[Modifier[HtmlElement]] = {
    lazy val available = downloads(answer.signal, Val(languages), environment, analyzer)

    lazy val drawing = if !offersDrawing then Val(None) else analyzer.statusOf(answer.signal.distinct).map {
      case Loadable.Ready(analysis) =>
        analysis.drawing.toOption.flatMap(commands => TurtleGradingLogic.checked(TurtleGraphic(commands)).toOption).filter(_.drawn.nonEmpty)
      case _ => None
    }

    Seq(offered(config, _.projectDownload, ProjectDownloadButton.perLanguage(answer.signal, languages, language => available.map(_(language)).distinct, environment.labels.execution.download,
      downloadAs, environment.labels.messages, environment.mode.projectName, drawing)),
      offered(config, _.projectUpload, upload(answer, environment)))
  }

  /** What downloading `answer` in each of `languages` does, by its analysis ([[ProgramDownload.consequence]]). */
  private def downloads(answer: Signal[ProgrammingState], languages: Signal[Seq[ProgrammingLanguage]], environment: EvaEditorEnvironment,
      analyzer: ProgramAnalyzer): Signal[ProgrammingLanguage => Availability] = {
    val requests = answer.distinct.combineWith(languages.distinct).map(ConversionAnalysisRequest(_, _, normalize = true))
    requests.combineWith(analyzer.conversionStatusOf(requests), environment.labels.conversion).map((request, status, texts) =>
      language => texts.download(status match {
        case Loadable.Ready(analysis) => ProgramDownload.consequence(request.state, language, analysis).fold(Loadable.Pending)(Loadable.Ready(_))
        case Loadable.Pending => Loadable.Pending
        case failed: Loadable.Failed => failed
      }))
  }

  /** The import; it may depend on the libraries of the starting answer (the exercise's), else on those of `answer`. */
  private def upload(answer: Var[ProgrammingState], environment: EvaEditorEnvironment): Element =
    ProjectImportDialog.button(answer, environment.startingAnswer.fold(answer.signal.map(_.availableDependencies))(start =>
      Val(start.availableDependencies)), environment.labels.projectImport, environment.labels.stateDialogs, environment.labels.conversion, environment.humanLanguage)

  private def offered(config: Signal[EvaEditorConfig], enabled: EvaEditorConfig => Boolean, create: => Element): Modifier[HtmlElement] =
    child.maybe <-- config.map(enabled).distinct.map(Option.when(_)(create))
}
