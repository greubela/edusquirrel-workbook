package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.DeferredRendering
import it.evadid.vm.simulation.{ProgramRun, ProgramRunConfig}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.{ExecutionContextInformation, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationReader, AnnotationRequest}
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.interactions.programming.ProgramRunAnnotator

import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.FiniteDuration
import scala.util.Try

/** How previews run a program: as a static run of the answer they show ([[AnnotationFormat.ProgramRunFormat]],
  * [[AnnotationRequest.RunProgram]]), the one way Eva's Run and the graders run it too, so equal runs are shared and an
  * answer's runs are recorded in its history. `reader` reads the annotations of a state.
  */
final case class PreviewRuns(reader: ProgrammingState => AnnotationReader[ProgrammingState]) {
  /** The run `run` of `state`; fails with the reason when the annotation does not complete. */
  def run(state: ProgrammingState, run: ProgramRunConfig): Future[ProgramRun] =
    reader(state).annotation(AnnotationFormat.ProgramRunFormat, AnnotationRequest.RunProgram(run), force = true)

  /** The run `run` of `source`'s state once it has rested ([[DeferredRendering]]), so typing stays responsive. */
  def rendering(source: Signal[ProgrammingState], run: ProgramRunConfig, delay: FiniteDuration = DeferredRendering.defaultDelay)
    (using ExecutionContext): DeferredRendering[ProgrammingState, ProgramRun] =
    new DeferredRendering[ProgrammingState, ProgramRun](source, this.run(_, run), delay)
}

object PreviewRuns {
  /** Runs of `exercise`'s answers, in the feedback control of `interactions`' current session: an answer of its history
    * records them; another state (e.g. a submitted answer on the grading page) shares them without recording.
    */
  def of[F <: InteractionFormat](interactions: InteractionController, exercise: WorkbookInteractionElement[F])
    (using programs: InteractionFormat.State[F] =:= ProgrammingState): PreviewRuns =
    PreviewRuns(state => programs.substituteCo[AnnotationReader](interactions.feedback(exercise).annotationReader(programs.flip(state))))

  /** Runs of programs outside an exercise (fixed or localized), generated with `execution` and recorded nowhere. */
  def unrecorded(execution: ExecutionContextInformation): PreviewRuns =
    PreviewRuns(state => AnnotationReader.unrecorded(state, List(ProgramRunAnnotator()), execution))

  /** A prepared run as previews show it: the run, else the reason it is unavailable (the program cannot run or the
    * annotation failed).
    */
  def outcome(prepared: Try[ProgramRun]): Either[String, ProgramRun] =
    prepared.toEither.left.map(error => Option(error.getMessage).getOrElse(error.getClass.getSimpleName))
      .flatMap(run => run.unrunnable.toLeft(run))
}
