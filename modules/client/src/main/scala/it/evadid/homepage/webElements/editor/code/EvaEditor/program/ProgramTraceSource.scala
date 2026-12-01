package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import com.raquo.laminar.api.L.*
import it.evadid.util.logging.Logger
import it.evadid.vm.editing.CommitSize
import it.evadid.vm.simulation.python.ProgramTrace
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationState}
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance

import scala.concurrent.ExecutionContext

/** How Eva's program output tab runs the program: `run` commits what the editor shows (up to unreadable statements,
  * [[CommitSize]]) and requests a new trace annotation of the exercise's current answer, `stop` stops it, and
  * `annotation` is that answer's trace, running or recorded. The feedback control owns the run; the tab only shows it.
  */
final case class ProgramTraceSource(annotation: Signal[Option[AnnotationState[ProgramTrace]]], run: () => Unit, stop: () => Unit)

object ProgramTraceSource {
  /** The trace annotations of `exercise` in the feedback control of `interactions`' current session. */
  def of[F <: InteractionFormat](interactions: InteractionController, exercise: WorkbookInteractionElement[F], logger: Logger)
      (using programs: InteractionFormat.State[F] =:= ProgrammingState): ProgramTraceSource = {
    val format = programs.substituteContra[[S] =>> AnnotationFormat[S, ProgramTrace]](AnnotationFormat.ProgramTraceFormat)
    // An unchanged answer is ignored by the controller.
    def commit(): Unit = {
      val committed = ProgrammingState.committed(programs(interactions.currentValue(exercise)), CommitSize.Unreadable)
      interactions.applyUserChange(exercise, programs.flip(committed),
        _ => if ProgrammingState.hasUncommitted(committed) then UpdateImportance.MINOR else UpdateImportance.MAJOR)
    }
    def run(): Unit = {
      commit()
      interactions.feedback(exercise).getOrCalculateAnnotation(format, force = true).failed
        .foreach(error => logger.logExceptionWarn(s"The program of ${exercise.elementId} did not run", error))(using ExecutionContext.parasitic)
    }
    ProgramTraceSource(interactions.annotationSignal(exercise, format), () => run(), () => interactions.feedback(exercise).stopAnnotation(format))
  }
}
