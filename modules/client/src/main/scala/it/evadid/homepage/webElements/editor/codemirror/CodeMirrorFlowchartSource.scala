package it.evadid.homepage.webElements.editor.codemirror

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.LanguageProfile
import it.evadid.vm.analysis.FlowchartGutter
import it.evadid.vm.worker.WorkerCommands.FlowchartRequest
import it.evadid.vm.code.defining.BeDependency
import it.evadid.homepage.control.singletons.PageWorkers

import scala.concurrent.Future

/** A language's flowchart gutter: charts of the editor's text, computed asynchronously. A language without a
  * source shows no gutter rather than an approximation.
  */
trait CodeMirrorFlowchartSource {
  /** The chart of `source`, read as a program depending on `dependencies`. */
  def chart(source: String, dependencies: Set[BeDependency]): Future[FlowchartGutter.Chart]
}

object CodeMirrorFlowchartSource {
  /** The page's charts ([[it.evadid.workbook.interactions.programming.forms.ProgramForms.flowchart]]) of a language that
    * is charted ([[LanguageProfile.charted]]).
    */
  def forLanguage(language: ProgrammingLanguage): Option[CodeMirrorFlowchartSource] =
    Option.when(LanguageProfile.of(language).exists(_.charted))((source, dependencies) =>
      PageWorkers.programForms.flowchart(FlowchartRequest(language, source, dependencies)))
}
