package it.evadid.workbook.abstractions

import it.evadid.workbook.interactions.gpt.LlmConfiguration
import it.evadid.workbook.session.user.User
import it.evadid.core.datastructures.language.LanguageTexts
import it.evadid.core.datastructures.state.observable.ObservableValue
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.core.util.error.{FailureCause, SerializedException}

import it.evadid.vm.execution.ProgramEngine
import it.evadid.workbook.interactions.programming.forms.{ProgramFormCommands, ProgramForms, ProgramWorkers}
import it.evadid.workbook.interactions.network.{NetworkDataset, NetworkImages}

import scala.concurrent.{ExecutionContext, Future}

trait ExecutionContextInformation {

  def llmConfiguration: Option[LlmConfiguration] = None

  /** The account using the workbook, also a local one; requests name it for the backend's logs, never for access. */
  def user: Option[User] = None

  /** The one client that runs this context's commands, usually an [[it.evadid.distribution.clients.ExecutionClientChain]]
    * that picks the handler for each command. Send to it only through
    * [[it.evadid.distribution.command.ExecutionCommandFactory.sendCommandTo]].
    */
  def executor: ExecutionClient

  /** The language-map texts for the viewer's current languages, as the client shows them; `None` where no maps are
    * loaded.
    */
  def languageTexts: Option[ObservableValue[LanguageTexts]] = None

  def futureExecutionContext: ExecutionContext

  /** Where this context runs programs, analyses them and compares their drawings: a client shares its workers and results
    * with the page's editors and previews; computed here by default, with runs in Pyodide on [[executor]].
    */
  lazy val programs: ProgramForms = {
    given ExecutionContext = futureExecutionContext

    ProgramForms(ProgramFormCommands.execution, ProgramWorkers(executor))
  }

  /** The engine the user prefers for their own runs (Run, the green flags, the run after a change): their setting
    * ([[it.evadid.workbook.session.user.FractionalCodeEditorConfig.runner]]); statically where none is known.
    */
  def preferredEngine: ProgramEngine = ProgramEngine.Static

  /** The images of the network trainer's data set `dataset` ([[NetworkImages.load]] of its ZIP file): a client loads the
    * file from the site's resources and shares the images; fails where no resources are reachable.
    */
  def networkImages(dataset: NetworkDataset): Future[NetworkImages] =
    Future.failed(SerializedException.failed(FailureCause.Unavailable, s"The data set ${dataset.file} cannot be loaded here"))

}

object ExecutionContextInformation {

  val default: ExecutionContextInformation = new ExecutionContextInformation() {

    override def executor: ExecutionClient = ExecutionClient(Nil)

    override def futureExecutionContext: ExecutionContext = ExecutionContext.global
  }

}