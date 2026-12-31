package it.evadid.homepage.webElements.editor.code.eva.program

import com.raquo.laminar.api.L.*
import it.evadid.core.util.logging.Logger
import it.evadid.workbook.abstractions.{InteractionFormat, StateReference, WorkbookInteractionElement}
import it.evadid.core.datastructures.state.LatestResult
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest}
import it.evadid.workbook.abstractions.feedback.FeedbackState
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.vm.state.ProgrammingState

import java.time.Instant
import scala.concurrent.ExecutionContext

/** An annotation of an exercise's current answer that Eva requests and shows, owned by the exercise's feedback control:
  * `run` asks the editors to commit their drafts ([[InteractionController.requestCommit]]: up to unreadable statements,
  * [[it.evadid.vm.editing.commits.CommitSize]]) and requests a new annotation for the current answer, which reuses a
  * completed one of an unchanged answer ([[it.evadid.workbook.control.FeedbackControl.getOrCalculateAnnotation]]);
  * `stop` stops it. `annotation` is that answer's annotation for the latest request, running or recorded, `program` the
  * answer, `requested` when `run` was last called, and `latest` the latest result for the latest request
  * ([[InteractionSignals.latestAnnotation]]), which views of the result show while the answer has none. Each request is completed (`completed` of
  * [[RequestedAnnotation.of]], a run's engine), the first one too.
  */
final case class RequestedAnnotation[A](annotation: Signal[FeedbackState[A]], program: Signal[Option[ProgrammingState]],
    run: AnnotationRequest => Unit, stop: () => Unit, requested: Signal[Option[Instant]],
    latest: Signal[Option[LatestResult[StateReference, A]]] = Val(None))

object RequestedAnnotation {
  /** The annotation of `format` of `exercise`'s answer, in the feedback control of `interactions`' current session, for
    * each request as `completed` completes it.
    */
  def of[F <: InteractionFormat, A](interactions: InteractionController, exercise: WorkbookInteractionElement[F],
      format: AnnotationFormat[ProgrammingState, A], logger: Logger, completed: AnnotationRequest => AnnotationRequest = identity)
    (using programs: InteractionFormat.State[F] =:= ProgrammingState): RequestedAnnotation[A] = {
    val typed = programs.substituteContra[[S] =>> AnnotationFormat[S, A]](format)
    val requested = Var(Option.empty[Instant])
    val request = Var[AnnotationRequest](completed(AnnotationRequest.OfAnswer))

    def run(requestedOne: AnnotationRequest): Unit = {
      val asked = completed(requestedOne)
      requested.set(Some(Instant.now()))
      request.set(asked)
      interactions.requestCommit(exercise)
      interactions.feedback(exercise).getOrCalculateAnnotation(typed, force = true, asked).failed
        .foreach(error => logger.logExceptionWarn(s"The program of ${exercise.elementId} did not run (${format.persistedName})", error))(using ExecutionContext.parasitic)
    }

    val program = interactions.historySignal(exercise).map(_.latestAnswer.map(answer => programs(answer.value)))
    RequestedAnnotation(request.signal.flatMapSwitch(asked => interactions.annotationSignal(exercise, typed, asked)), program, run,
      () => interactions.feedback(exercise).stopAnnotation(typed, request.now()), requested.signal,
      request.signal.flatMapSwitch(asked => interactions.latestAnnotation(exercise, typed, asked)))
  }
}
