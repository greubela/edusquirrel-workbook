package it.evadid.homepage.control.analysis

import it.evadid.workbook.registry.Commands.given
import it.evadid.distribution.clients.{ExecutionClient, SharedWorkerExecutionClient, WebWorkerExecutionClient}
import it.evadid.distribution.command.ExecutionProgress
import it.evadid.core.util.error.SerializedException
import it.evadid.distribution.formats.{ExecutionClientResponse, WorkerExecutionProtocol}
import it.evadid.distribution.formats.ExecutionClientResponse.ExecutionClientResponseTimestamps
import it.evadid.core.util.logging.Logger
import it.evadid.core.util.logging.derived.PrintToStdLogger
import org.scalajs.dom
import upickle.default.*

import scala.collection.mutable.ListBuffer
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import it.evadid.vm.worker.WorkerCommands
import it.evadid.homepage.webElements.editor.code.eva
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.ProgrammingStateConverter
import scala.concurrent.Future
import java.time.Instant

/** A stand-in for worker.js in specs: requests are answered by local execution clients (e.g. the core analysis),
  * through the same message protocol and [[WebWorkerExecutionClient]] the page uses.
  */
final class LocalWorker(executor: ExecutionClient, timeoutMilliseconds: Double = 5000) {
  private val logger = Logger.withNameAndPrefixes(Some("local-worker"), PrintToStdLogger.printNothing)
  val received = ListBuffer.empty[String]
  var terminated = false
  private lazy val raw: js.Dynamic = js.Dynamic.literal(
    postMessage = ((message: String) => {
      received += received.size.toString
      val request = read[WorkerExecutionProtocol.Request](message)
      // Like the worker's server: its start and progress are posted while the command runs, a failure is answered with its error.
      val progress = ExecutionProgress(update => queue.execute(() => deliver(WorkerExecutionProtocol.Progress(request.requestId, update))),
        () => queue.execute(() => deliver(WorkerExecutionProtocol.Started(request.requestId))))
      val arrived = Instant.now()
      executor.executeResponse(logger, request.command, progress).recover { case error =>
        ExecutionClientResponse.forError(ExecutionClientResponseTimestamps(arrived, arrived, Instant.now()), SerializedException(error), request.command)
      }.foreach(response => deliver(WorkerExecutionProtocol.Response(request.requestId, response)))
    }): js.Function1[String, Unit],
    terminate = (() => {
      terminated = true
    }): js.Function0[Unit])

  private def deliver(reply: WorkerExecutionProtocol.Reply): Unit =
    if !terminated then raw.selectDynamic("onmessage").asInstanceOf[js.Function1[dom.MessageEvent, Unit]](
      js.Dynamic.literal(data = write(reply)).asInstanceOf[dom.MessageEvent])

  lazy val client: WebWorkerExecutionClient = WebWorkerExecutionClient.fromWorker(raw.asInstanceOf[dom.Worker], timeoutMilliseconds)
}

object LocalWorker {
  /** A page analyzer whose worker runs the core [[it.evadid.vm.analysis.ProgramAnalysis]] and conversion analysis locally. */
  def analyzer(): it.evadid.homepage.control.analysis.ProgramAnalyzer = {
    val executor = ExecutionClient(Seq(WorkerCommands.programAnalysis
      .toLocalExecutionClient((request, _) => Future(ProgramAnalysis.of(request.state, request.entry))),
      WorkerCommands.conversionAnalysis.toLocalExecutionClient((request, _) =>
        Future(ProgrammingStateConverter.conversionAnalysis(request.state, request.targets)))))
    val workers = Factory(executor)
    it.evadid.homepage.control.analysis.ProgramAnalyzer(SharedWorkerExecutionClient(() => workers()))
  }

  /** Creates a fresh worker per call, as a superseded or failed request discards its worker. */
  final class Factory(executor: ExecutionClient) {
    val created = ListBuffer.empty[LocalWorker]

    def apply(timeoutMilliseconds: Double = 5000): WebWorkerExecutionClient = {
      val worker = LocalWorker(executor, timeoutMilliseconds)
      created += worker
      worker.client
    }
  }
}
