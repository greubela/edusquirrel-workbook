package it.evadid.homepage.webElements.editor.code.eva.program

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.basic.DeferredRendering
import it.evadid.vm.execution.{ExecutionOutcome, ProgramRunRecord, ProgramRunRequest}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.{ExecutionContextInformation, InteractionEditorLabel, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationReader, AnnotationRequest}
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.interactions.programming.ProgramRunAnnotator

import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.FiniteDuration
import scala.util.Try

/** How previews run a program: as a static run of the answer they show ([[AnnotationFormat.ProgramRunFormat]],
  * [[AnnotationRequest.Run]]), the one way Eva's Run and the graders run it too, so equal runs are shared and an
  * answer's runs are recorded in its history. `reader` reads the annotations of a state.
  */
final case class PreviewRuns(reader: ProgrammingState => AnnotationReader[ProgrammingState]) {
  /** The run `run` of `state`; fails with the reason when the annotation does not complete. */
  def run(state: ProgrammingState, run: ProgramRunRequest): Future[ProgramRunRecord] =
    reader(state).annotation(AnnotationFormat.ProgramRunFormat, AnnotationRequest.Run(run), force = true)

  /** The run `run` of `source`'s state once it has rested ([[DeferredRendering]]), so typing stays responsive. */
  def rendering(source: Signal[ProgrammingState], run: ProgramRunRequest, delay: FiniteDuration = DeferredRendering.defaultDelay)
    (using ExecutionContext): DeferredRendering[ProgrammingState, ProgramRunRecord] =
    new DeferredRendering[ProgrammingState, ProgramRunRecord](source, this.run(_, run), delay)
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
  def outcome(prepared: Try[ProgramRunRecord]): Either[String, ProgramRunRecord] =
    prepared.toEither.left.map(error => Option(error.getMessage).getOrElse(error.getClass.getSimpleName))
      .flatMap(run => run.outcome match {
        case ExecutionOutcome.Unrunnable(reason) => Left(reason)
        case _ => Right(run)
      })

  /** Why a preview shows no complete run, in page words: a run stopped at a part that cannot run as the console words
    * it (`ProgramExecution-StoppedAt`, decision D7 of docs/architecture/messages.md), any other `message` after the `heading`
    * label (e.g. `ProgramData-Failed`).
    */
  def problem(heading: LanguageMapContentId, message: String, text: LanguageMapContentId => Signal[String]): Signal[String] =
    ProgrammingExecutionPanel.stoppedPart(message).fold(text(heading).map(prefix => s"$prefix $message"))(part =>
      text(InteractionEditorLabel.ProgramExecution("StoppedAt")).map(_.filledIn(Seq(part))))
}
