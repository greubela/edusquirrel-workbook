package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.uml.UmlClassDiagram
import it.evadid.distribution.command.SerializedException
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.distribution.commandTypes.WorkerCommands.ProgramAnalysisRequest
import it.evadid.vm.BeProgram
import it.evadid.vm.structure.BeUmlDiagram
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRun, WorkbookInteractionAnnotator}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ClassDiagramFormat
import it.evadid.workbook.interactions.programming.state.ProgrammingState

import scala.concurrent.{ExecutionContext, Future}

/** Annotates a program with its class diagram ([[ClassDiagramFormat]]), derived from the shared BeExpression by the
  * worker's program analysis (or, without a worker, directly in this context), asynchronously. It runs after every
  * change of the answer; a newer run stops the older one. A program that cannot be read fails the annotation, and
  * editors keep showing the newest diagram the history holds ([[it.evadid.workbook.history.InteractionHistory.latestCompletedAnnotation]]).
  */
final case class ClassDiagramAnnotator(environment: ProgrammingEnvironment,
    override val runningBehavior: FeedbackRunningBehavior = FeedbackRunningBehavior.RUN_ALWAYS)
    extends WorkbookInteractionAnnotator[ProgrammingState, UmlClassDiagram] {
  val format: AnnotationFormat[ProgrammingState, UmlClassDiagram] = ClassDiagramFormat
  override val maxConcurrentRuns: Int = 1

  def annotate(state: ProgrammingState, execution: ExecutionContextInformation, partial: UmlClassDiagram => Unit): AnnotationRun[UmlClassDiagram] = {
    given ExecutionContext = execution.futureExecutionContext
    val diagram = execution.availableExecutionClients.headOption.fold(
      // Without a worker, only the diagram is derived: the full analysis would also run the program.
      Future(BeUmlDiagram(BeProgram(state.inEnvironment(environment).expression.expression), Some(state.associatedLanguage))))(client =>
      WorkerCommands.programAnalysis.sendCommandTo(client, ProgramAnalysisRequest(state, environment)).map(_.result.classDiagram)
        .flatMap(_.fold(reason => Future.failed(SerializedException(reason)), Future.successful)))
    AnnotationRun(diagram, () => ())
  }
}
