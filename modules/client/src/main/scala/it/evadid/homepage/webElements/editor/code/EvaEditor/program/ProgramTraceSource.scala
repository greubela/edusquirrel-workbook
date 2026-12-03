package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import com.raquo.laminar.api.L.*
import it.evadid.util.logging.Logger
import it.evadid.vm.simulation.python.ProgramTrace
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, AnnotationState}
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.state.ProgrammingState

import scala.concurrent.ExecutionContext

/** How Eva runs the program: `run` asks the editors to commit their drafts ([[InteractionController.requestCommit]]: up
  * to unreadable statements, [[it.evadid.vm.editing.commits.CommitSize]]) and requests a new trace annotation of the
  * exercise's current answer, from its first main method (the output tab's Run, [[AnnotationRequest.OfAnswer]]) or a
  * chosen one (a main method's green flag, [[AnnotationRequest.RunMain]]); `stop` stops it, and `annotation` is that
  * answer's trace, running or recorded. The feedback control owns the run; the tab only shows it.
  */
final case class ProgramTraceSource(annotation: Signal[Option[AnnotationState[ProgramTrace]]], run: AnnotationRequest => Unit, stop: () => Unit)

object ProgramTraceSource {
  /** The trace annotations of `exercise` in the feedback control of `interactions`' current session. */
  def of[F <: InteractionFormat](interactions: InteractionController, exercise: WorkbookInteractionElement[F], logger: Logger)
      (using programs: InteractionFormat.State[F] =:= ProgrammingState): ProgramTraceSource = {
    val format = programs.substituteContra[[S] =>> AnnotationFormat[S, ProgramTrace]](AnnotationFormat.ProgramTraceFormat)
    def run(request: AnnotationRequest): Unit = {
      interactions.requestCommit(exercise)
      interactions.feedback(exercise).getOrCalculateAnnotation(format, force = true, request).failed
        .foreach(error => logger.logExceptionWarn(s"The program of ${exercise.elementId} did not run", error))(using ExecutionContext.parasitic)
    }
    ProgramTraceSource(interactions.annotationSignal(exercise, format), run, () => interactions.feedback(exercise).stopAnnotation(format))
  }
}
