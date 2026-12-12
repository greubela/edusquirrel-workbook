package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import com.raquo.laminar.api.L.*
import it.evadid.util.logging.Logger
import it.evadid.vm.simulation.python.ProgramTrace
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, AnnotationState}
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.state.ProgrammingState

import java.time.Instant
import scala.concurrent.ExecutionContext

/** How Eva runs the program: `run` asks the editors to commit their drafts ([[InteractionController.requestCommit]]: up
  * to unreadable statements, [[it.evadid.vm.editing.commits.CommitSize]]) and requests a new trace annotation of the
  * exercise's current answer, from its first main method (the output tab's Run, [[AnnotationRequest.OfAnswer]]) or a
  * chosen one (a main method's green flag, [[AnnotationRequest.RunMain]]); `stop` stops it, and `annotation` is that
  * answer's trace, running or recorded. `requested` is when `run` was last called: an unchanged answer's completed
  * trace is not run again ([[it.evadid.workbook.control.FeedbackControl.getOrCalculateAnnotation]]), so a trace
  * recorded before it answered that request. The feedback control owns the run; the tab only shows it.
  */
final case class ProgramTraceSource(annotation: Signal[Option[AnnotationState[ProgramTrace]]], run: AnnotationRequest => Unit, stop: () => Unit,
    requested: Signal[Option[Instant]] = Val(None))

object ProgramTraceSource {
  /** The trace annotations of `exercise` in the feedback control of `interactions`' current session. */
  def of[F <: InteractionFormat](interactions: InteractionController, exercise: WorkbookInteractionElement[F], logger: Logger)
      (using programs: InteractionFormat.State[F] =:= ProgrammingState): ProgramTraceSource = {
    val format = programs.substituteContra[[S] =>> AnnotationFormat[S, ProgramTrace]](AnnotationFormat.ProgramTraceFormat)
    val requested = Var(Option.empty[Instant])
    def run(request: AnnotationRequest): Unit = {
      requested.set(Some(Instant.now()))
      interactions.requestCommit(exercise)
      interactions.feedback(exercise).getOrCalculateAnnotation(format, force = true, request).failed
        .foreach(error => logger.logExceptionWarn(s"The program of ${exercise.elementId} did not run", error))(using ExecutionContext.parasitic)
    }
    ProgramTraceSource(interactions.annotationSignal(exercise, format), run, () => interactions.feedback(exercise).stopAnnotation(format),
      requested.signal)
  }
}
