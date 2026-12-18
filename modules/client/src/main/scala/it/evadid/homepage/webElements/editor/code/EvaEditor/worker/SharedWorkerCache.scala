package it.evadid.homepage.webElements.editor.code.EvaEditor.worker

import it.evadid.core.datastructures.storage.{AsyncCacheFunction, EvaDataCache}
import it.evadid.distribution.command.ExecutionCommandFactory
import it.evadid.core.util.logging.derived.ConsoleLogger

/** Results of one worker command per key, kept by the shared [[EvaDataCache]]: identical requests share one
  * worker request, the latest `capacity` keys are kept and a failed request is retried by the next one.
  */
object SharedWorkerCache {
  def apply[K, Req, Res](command: ExecutionCommandFactory[Req, Res], request: K => Req, worker: SharedWorker,
                            capacity: Int = 32): EvaDataCache[K, Res] =
    EvaDataCache(ConsoleLogger(s"SharedWorkerCache(${command.name})"), AsyncCacheFunction(key => worker.send(command, request(key))),
      capacity = Some(capacity))
}
