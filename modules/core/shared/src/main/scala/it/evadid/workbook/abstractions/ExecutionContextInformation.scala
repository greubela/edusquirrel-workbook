package it.evadid.workbook.abstractions

import it.evadid.workbook.interactions.gpt.LlmConfiguration
import it.evadid.workbook.session.user.User
import it.evadid.core.datastructures.language.LanguageTexts
import it.evadid.core.datastructures.state.observable.ObservableValue
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.core.util.error.{FailureCause, SerializedException}

import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.execution.{ProgramEngine, ProgramRunRecord, ProgramRunRequest}
import it.evadid.workbook.interactions.programming.ProgramRunAnnotator
import it.evadid.workbook.interactions.network.{NetworkDataset, NetworkImages}
import it.evadid.vm.state.ProgrammingState

import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.FiniteDuration

trait ExecutionContextInformation {

  def llmConfiguration: Option[LlmConfiguration] = None

  /** The account using the workbook, also a local one; requests name it for the backend's logs, never for access. */
  def user: Option[User] = None

  /** The one client that runs this context's commands, usually an [[it.evadid.distribution.clients.ExecutionClientPool]]
    * that picks the handler for each command. Send to it only through
    * [[it.evadid.distribution.command.ExecutionCommandFactory.sendCommandTo]].
    */
  def executor: ExecutionClient

  /** The language-map texts for the viewer's current languages, as the client shows them; `None` where no maps are
    * loaded.
    */
  def languageTexts: Option[ObservableValue[LanguageTexts]] = None

  def futureExecutionContext: ExecutionContext

  /** A new client of its own for work that may not end, such as running a program; closing it stops that work, and
    * so does a request that runs longer than `timeout`, failing with [[it.evadid.distribution.command.ExecutionTimedOut]].
    * `None` where only shared clients exist.
    */
  def isolatedExecution(timeout: FiniteDuration): Option[ExecutionWorker] = None

  /** The analysis of `state` ([[ProgramAnalysis.of]], from its first main method), which carries its startup run: a
    * client answers from the analyses it shares, so the startup run runs once; computed here by default.
    */
  def analysis(state: ProgrammingState): Future[ProgramAnalysis] = Future(ProgramAnalysis.of(state))(using futureExecutionContext)

  /** The engine the user prefers for their own runs (Run, the green flags, the run after a change): their setting
    * ([[it.evadid.workbook.session.user.FractionalCodeEditorConfig.runner]]); statically where none is known.
    */
  def preferredEngine: ProgramEngine = ProgramEngine.Static

  /** The record of `request`'s run of `state`, a program that is no answer, such as a sample solution or the program of
    * a find-the-line exercise ([[it.evadid.workbook.interactions.programming.ProgramRunAnnotator.result]]): an answer's
    * runs are its annotations instead. A client shares equal runs of a page; run here by default.
    */
  def run(state: ProgrammingState, request: ProgramRunRequest): Future[ProgramRunRecord] =
    ProgramRunAnnotator.result(state, request, this)

  /** The images of the network trainer's data set `dataset` ([[NetworkImages.load]] of its ZIP file): a client loads the
    * file from the site's resources and shares the images; fails where no resources are reachable.
    */
  def networkImages(dataset: NetworkDataset): Future[NetworkImages] =
    Future.failed(SerializedException.failed(FailureCause.Unavailable, s"The data set ${dataset.file} cannot be loaded here"))

}

/** The client a piece of work runs on, and how to `release` it when the work ends or is stopped: closing a worker of the
  * work's own ([[ExecutionContextInformation.isolatedExecution]]) stops the work; a shared one keeps running.
  */
final case class ExecutionWorker(client: ExecutionClient, release: () => Unit)

object ExecutionContextInformation {

  val default: ExecutionContextInformation = new ExecutionContextInformation() {

    override def executor: ExecutionClient = ExecutionClient(Nil)

    override def futureExecutionContext: ExecutionContext = ExecutionContext.global
  }

}