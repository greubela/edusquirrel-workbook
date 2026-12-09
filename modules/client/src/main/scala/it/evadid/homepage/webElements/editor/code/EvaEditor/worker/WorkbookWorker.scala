package it.evadid.homepage.webElements.editor.code.EvaEditor.worker

import it.evadid.distribution.clients.WebWorkerExecutionClient
import it.evadid.facades.Workers
import it.evadid.homepage.control.startup.ClientRuntimeConfig

/** New instances of the workbook worker (`worker.js`). */
object WorkbookWorker {
  /** A new worker; `timeoutMilliseconds` bounds each request. Closing it terminates the worker. */
  def create(timeoutMilliseconds: Double = 30000): WebWorkerExecutionClient =
    WebWorkerExecutionClient.fromWorker(Workers.classic(ClientRuntimeConfig.workerUrl).createLoadedInstance(), timeoutMilliseconds)
}
