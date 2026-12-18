package it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.core.datastructures.vectorShapes.renderer.FlowchartGutter
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.vm.code.defining.BeDependency
import it.evadid.homepage.control.singletons.PageWorkers
import it.evadid.homepage.webElements.editor.code.EvaEditor.worker.SharedWorkerCache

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

  lazy val python: CodeMirrorFlowchartSource = charted(Python)
  /** Java programs, classes or single methods (the Function Mode editor). */
  lazy val java: CodeMirrorFlowchartSource = charted(Java)

  def forLanguage(language: ProgrammingLanguage): Option[CodeMirrorFlowchartSource] = language match {
    case Python => Some(python)
    case Java => Some(java)
    case _ => None
  }
}
