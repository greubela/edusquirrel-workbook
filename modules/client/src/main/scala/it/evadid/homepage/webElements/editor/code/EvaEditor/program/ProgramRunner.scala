package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import it.evadid.distribution.clients.WebWorkerExecutionClient
import it.evadid.distribution.command.ExecutionProgress
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.distribution.commandTypes.WorkerCommands.{RunPythonRequest, RunPythonResult}
import it.evadid.homepage.webElements.editor.code.EvaEditor.worker.LatestWorkerRequest
import it.evadid.vm.simulation.python.{ProgramLogEvent, PythonTurtleCalls}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Dynamic execution: runs Python (as written, or converted from another language by [[ProgramAnalyzer]]) in
  * Pyodide inside the workbook worker, with console output, network access and real Python semantics.
  *
  * Turtle calls draw nothing here but are traced into the run's log; drawings are static and come from the
  * BeExpression analysis. A new run or
  * [[cancel]] terminates the previous run's worker, which also stops an endless loop.
  */
final class ProgramRunner(createWorker: () => WebWorkerExecutionClient = () => LatestWorkerRequest.workbookWorker(120000)) {
  /** One run; identity keeps two runs of the same program from sharing a result. */
  private final class Run(val request: RunPythonRequest)

  private val request = LatestWorkerRequest[Run, RunPythonRequest, RunPythonResult](WorkerCommands.runPython, _.request, createWorker)

  /** The run's console log: what it printed, its error stream and its traced calls, in order. While the program
    * runs, `live` receives the log's new entries in batches; together they are a prefix of the final log, and all
    * a failed run leaves.
    */
  def run(python: String, live: Seq[ProgramLogEvent] => Unit = _ => ()): Future[Seq[ProgramLogEvent]] =
    request(Run(RunPythonRequest(python, turtleCalls = PythonTurtleCalls.Traced)), ExecutionProgress.of(live)).map(_.log)

  def cancel(): Unit = request.cancel()

  def close(): Unit = request.close()
}
