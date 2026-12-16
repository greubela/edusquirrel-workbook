package it.evadid.workbook.abstractions

import it.evadid.llm.LlmConfiguration
import it.evadid.core.datastructures.user.User
import it.evadid.core.datastructures.language.control.LanguageMapIdResolver
import it.evadid.distribution.clients.ExecutionClient

import scala.concurrent.ExecutionContext
import scala.concurrent.duration.FiniteDuration

trait ExecutionContextInformation {

  def llmConfiguration: Option[LlmConfiguration] = None

  /** The account using the workbook, also a local one; requests name it for the backend's logs, never for access. */
  def user: Option[User] = None

  def availableExecutionClients: Seq[ExecutionClient]

  def languageMapIdResolver: Option[LanguageMapIdResolver]

  def futureExecutionContext: ExecutionContext

  /** A new client of its own for work that may not end, such as running a program; closing it stops that work, and
    * so does a request that runs longer than `timeout`, failing with [[it.evadid.distribution.command.ExecutionTimedOut]].
    * `None` where only shared clients exist.
    */
  def isolatedExecution(timeout: FiniteDuration): Option[IsolatedExecution] = None

}

/** A client used by one piece of work only, and how to stop it. */
final case class IsolatedExecution(client: ExecutionClient, close: () => Unit)

object ExecutionContextInformation {

  val default: ExecutionContextInformation = new ExecutionContextInformation() {


    override def availableExecutionClients: Seq[ExecutionClient] = List()

    override def languageMapIdResolver: Option[LanguageMapIdResolver] = None

    override def futureExecutionContext: ExecutionContext = ExecutionContext.global
  }

}