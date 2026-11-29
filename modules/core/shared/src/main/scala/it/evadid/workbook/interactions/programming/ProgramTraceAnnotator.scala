package it.evadid.workbook.interactions.programming

import it.evadid.distribution.command.{ExecutionProgress, SerializedException}
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.distribution.commandTypes.WorkerCommands.{ProgramAnalysisRequest, RunPythonRequest}
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.simulation.python.{ProgramLogEvent, ProgramTrace, PythonTurtleCalls}
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRun, WorkbookInteractionAnnotator}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramTraceFormat
import it.evadid.workbook.interactions.programming.state.ProgrammingState

import scala.concurrent.{ExecutionContext, Future}

/** Runs a program dynamically and annotates it with its console log ([[ProgramTraceFormat]]): it converts the
  * program to Python through the shared BeExpression and runs it in Pyodide with traced turtle calls, on a worker of
  * its own that stopping terminates, so an endless loop never blocks the worker feedback shares. The log's entries
  * arrive as parts while the program runs.
  */
final case class ProgramTraceAnnotator(environment: ProgrammingEnvironment) extends WorkbookInteractionAnnotator[ProgrammingState, ProgramTrace] {
  val format: AnnotationFormat[ProgrammingState, ProgramTrace] = ProgramTraceFormat

  def annotate(state: ProgrammingState, execution: ExecutionContextInformation, partial: ProgramTrace => Unit): AnnotationRun[ProgramTrace] =
    execution.isolatedExecution() match {
      case None => AnnotationRun(Future.failed(SerializedException("Programs run only where a worker of their own is available")), () => ())
      case Some(isolated) =>
        given ExecutionContext = execution.futureExecutionContext
        val result = WorkerCommands.programAnalysis.sendCommandTo(isolated.client, ProgramAnalysisRequest(state, environment))
          .map(_.result.python).flatMap {
            case Left(reason) => Future.failed(SerializedException(reason))
            case Right(python) => WorkerCommands.runPython.sendCommandTo(isolated.client, RunPythonRequest(python, turtleCalls = PythonTurtleCalls.Traced),
              progress = ExecutionProgress.of[Seq[ProgramLogEvent]](entries => partial(ProgramTrace.of(entries))))
              .map(reply => ProgramTrace.of(reply.result.log))
          }.transform { outcome =>
            // The worker is released before the result is known.
            isolated.close()
            outcome
          }
        AnnotationRun(result, isolated.close)
    }
}
