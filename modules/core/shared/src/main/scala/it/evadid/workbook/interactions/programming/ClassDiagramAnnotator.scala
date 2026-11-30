package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.uml.UmlClassDiagram
import it.evadid.distribution.command.SerializedException
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.distribution.commandTypes.WorkerCommands.ProgramAnalysisRequest
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRun, WorkbookInteractionAnnotator}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ClassDiagramFormat
import it.evadid.workbook.interactions.programming.state.ProgrammingState

import scala.concurrent.{ExecutionContext, Future}

/** Annotates a program with its class diagram ([[ClassDiagramFormat]]), derived from the shared BeExpression by the
  * worker's program analysis (or in this context when no worker is available). It runs after each change of at least
  * MINOR importance; a newer run stops the older one. A program that cannot be read fails the annotation, and
  * editors keep showing the last diagram that was generated.
  */
final case class ClassDiagramAnnotator(environment: ProgrammingEnvironment,
    override val runningBehavior: FeedbackRunningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR)
    extends WorkbookInteractionAnnotator[ProgrammingState, UmlClassDiagram] {
  val format: AnnotationFormat[ProgrammingState, UmlClassDiagram] = ClassDiagramFormat
  override val maxConcurrentRuns: Int = 1

  def annotate(state: ProgrammingState, execution: ExecutionContextInformation, partial: UmlClassDiagram => Unit): AnnotationRun[UmlClassDiagram] = {
    given ExecutionContext = execution.futureExecutionContext
    val analysis = execution.availableExecutionClients.headOption.fold(Future(ProgramAnalysis.of(state, environment)))(client =>
      WorkerCommands.programAnalysis.sendCommandTo(client, ProgramAnalysisRequest(state, environment)).map(_.result))
    AnnotationRun(analysis.flatMap(_.classDiagram.fold(reason => Future.failed(SerializedException(reason)), Future.successful)), () => ())
  }
}
