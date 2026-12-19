package it.evadid.homepage.webElements.editor.code.EvaEditor.worker

import it.evadid.core.datastructures.state.State
import it.evadid.distribution.clients.WebWorkerExecutionClient
import it.evadid.distribution.command.{ExecutionCommand, ExecutionCommandFactory}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.Try

/** One worker shared by all its users on the page, created on the first request. A worker that stopped (timeout,
  * crash) refuses commands and is replaced on the next request; requests are never cancelled, so they must be
  * bounded, like static analysis and parsing. The worker is held in a core [[State]], which changes at once: a `Var`
  * changes only after the Airstream transaction it is set in, so several requests within one (the previews of a page
  * rendering together) each started a worker of their own.
  */
final class SharedWorker(create: () => WebWorkerExecutionClient) {
  private val current = State(Option.empty[WebWorkerExecutionClient])

  def send[Req, Res](command: ExecutionCommandFactory[Req, Res], request: Req): Future[Res] =
    Try {
      val usable = (client: WebWorkerExecutionClient) => client.canExecuteCommand(ExecutionCommand(command.name, ujson.Null))
      current.update(held => held.filter(usable).orElse(Some(create()))).now()
        .fold(Future.failed[Res](IllegalStateException("No worker")))(command.sendCommandTo(_, request).map(_.result))
    }.fold(Future.failed, identity)
}
