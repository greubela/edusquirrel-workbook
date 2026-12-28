package it.evadid.homepage.webElements.editor.codemirror

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.LanguageProfile
import it.evadid.vm.analysis.FlowchartGutter
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.code.defining.BeDependency
import it.evadid.homepage.control.singletons.PageWorkers
import it.evadid.homepage.control.analysis.SharedWorkerCache

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** A language's flowchart gutter: charts of the editor's text, computed asynchronously. A language without a
  * source shows no gutter rather than an approximation.
  */
trait CodeMirrorFlowchartSource {
  /** The chart of `source`, read as a program depending on `dependencies`. */
  def chart(source: String, dependencies: Set[BeDependency]): Future[FlowchartGutter.Chart]
}

object CodeMirrorFlowchartSource {
  /** Sources of `language` charted by the page's shared analysis worker. */
  private def charted(language: ProgrammingLanguage): CodeMirrorFlowchartSource = new CodeMirrorFlowchartSource {
    private val charts = SharedWorkerCache(WorkerCommands.flowchart,
      (key: (String, Set[BeDependency])) => WorkerCommands.FlowchartRequest(language, key._1, key._2),
      PageWorkers.analysis, capacity = 8)

    override def chart(source: String, dependencies: Set[BeDependency]): Future[FlowchartGutter.Chart] =
      charts.loadAsFuture(source -> dependencies)
  }

  /** One source per language whose source is charted ([[LanguageProfile.charted]]), so editors share its charts. */
  private lazy val sources: Map[ProgrammingLanguage, CodeMirrorFlowchartSource] =
    LanguageProfile.all.filter(_.charted).map(profile => profile.language -> charted(profile.language)).toMap

  def forLanguage(language: ProgrammingLanguage): Option[CodeMirrorFlowchartSource] = sources.get(language)
}
