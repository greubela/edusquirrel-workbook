package it.evadid.homepage.control.analysis

import it.evadid.core.datastructures.storage.{AsyncCacheFunction, EvaDataCache}
import it.evadid.distribution.clients.SharedWorkerExecutionClient
import it.evadid.distribution.command.ExecutionCommandFactory
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import it.evadid.core.util.logging.derived.ConsoleLogger

/** Results of one worker command per key, kept by the shared [[EvaDataCache]]: identical requests share one
  * worker request, the latest `capacity` keys are kept and a failed request is retried by the next one.
  */
object SharedWorkerCache {
  def apply[K, Req, Res](command: ExecutionCommandFactory[Req, Res], request: K => Req, worker: SharedWorkerExecutionClient,
                            capacity: Int = 32): EvaDataCache[K, Res] =
    EvaDataCache(ConsoleLogger(s"SharedWorkerCache(${command.name})"), AsyncCacheFunction(key => command.sendCommandTo(worker, request(key)).map(_.result)),
      capacity = Some(capacity))
}
