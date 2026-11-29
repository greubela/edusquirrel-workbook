package it.evadid.homepage.webElements.editor.code.EvaEditor.worker

import it.evadid.core.datastructures.storage.AsyncDataCache
import it.evadid.distribution.command.ExecutionCommandFactory
import it.evadid.util.logging.derived.ConsoleLogger

import scala.concurrent.{ExecutionContext, Future}

/** Results of one worker command per key, kept by the shared [[AsyncDataCache]]: identical requests share one
  * worker request, the latest `capacity` keys are kept and a failed request is retried by the next one.
  */
final class SharedWorkerCache[K, Req, Res](
    command: ExecutionCommandFactory[Req, Res],
    request: K => Req,
    worker: SharedWorker,
    capacity: Int = 32
) extends AsyncDataCache[K, Res](ConsoleLogger(s"SharedWorkerCache(${command.name})"), capacity = Some(capacity)) {
  override protected def executeLoading(key: K)(ec: ExecutionContext): Future[Res] = worker.send(command, request(key))

  // Keys are whole programs; their names suffice for the log.
  override protected def formatInputForLogging(key: K): String = key.getClass.getSimpleName

  override protected def formatOutputForLogging(result: Res): String = result.getClass.getSimpleName
}
