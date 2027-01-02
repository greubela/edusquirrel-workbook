package it.evadid.homepage.webElements.editor.code.eva.program

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.state.{LatestResult, LoadableSignals}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.execution.{ExecutionOutcome, ProgramRunRecord, ProgramRunRequest}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.{ExecutionContextInformation, InteractionEditorLabel, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationReader, AnnotationRequest}
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.interactions.programming.ProgramRunAnnotator

import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.*

/** How previews run a program: as a static run of the answer they show ([[AnnotationFormat.ProgramRunFormat]],
  * [[AnnotationRequest.Run]]), the one way Eva's Run and the graders run it too, so equal runs are shared and an
  * answer's runs are recorded in its history. `reader` reads the annotations of a state.
  */
final case class PreviewRuns(reader: ProgrammingState => AnnotationReader[ProgrammingState]) {
  /** The run `run` of `state`; fails with the reason when the annotation does not complete. */
  def run(state: ProgrammingState, run: ProgramRunRequest): Future[ProgramRunRecord] =
    reader(state).annotation(AnnotationFormat.ProgramRunFormat, AnnotationRequest.Run(run), force = true)

  /** The latest run `run` of `source`'s state ([[LoadableSignals.latestResultOf]]), started once the state has rested
    * for `delay`, so typing stays responsive: a run that cannot start keeps the previous one, outdated with the reason
    * ([[PreviewRuns.outcome]]).
    */
  def latest(source: Signal[ProgrammingState], run: ProgramRunRequest, delay: FiniteDuration = PreviewRuns.restingDelay)
    (using ExecutionContext): Signal[LatestResult[ProgrammingState, ProgramRunRecord]] =
    LoadableSignals.latestResultOf(source, delay.toMillis.toInt)(this.run(_, run).map(PreviewRuns.outcome))
}

object PreviewRuns {
  /** How long an answer rests before previews analyse or run it ([[PreviewRuns.latest]]).
    * Short: answers already change only after a pause in typing
    * ([[it.evadid.homepage.webElements.editor.commits.DraftCommits.commitDelayMillis]]), so waiting longer only delays the
    * drawing; the delay still merges changes that follow each other closely into one.
    */
  val restingDelay: FiniteDuration = 200.millis

  /** Runs of `exercise`'s answers, in the feedback control of `interactions`' current session: an answer of its history
    * records them; another state (e.g. a submitted answer on the grading page) shares them without recording.
    */
  def of[F <: InteractionFormat](interactions: InteractionController, exercise: WorkbookInteractionElement[F])
    (using programs: InteractionFormat.State[F] =:= ProgrammingState): PreviewRuns =
    PreviewRuns(state => programs.substituteCo[AnnotationReader](interactions.feedback(exercise).annotationReader(programs.flip(state))))

  /** Runs of programs outside an exercise (fixed or localized), generated with `execution` and recorded nowhere. */
  def unrecorded(execution: ExecutionContextInformation): PreviewRuns =
    PreviewRuns(state => AnnotationReader.unrecorded(state, List(ProgramRunAnnotator()), execution))

  /** A run as previews show it: none, with the reason, if the program cannot run. */
  def outcome(run: ProgramRunRecord): Either[MessageText, ProgramRunRecord] = run.outcome match {
    case ExecutionOutcome.Unrunnable(reason) => Left(reason)
    case _ => Right(run)
  }

  /** Why the shown run `outcome` is incomplete, in page words: a failure after the heading `failed` ([[problem]]) or, as
    * `limit`, an exceeded limit, of steps or of time; nothing for a completed run. A run that cannot start is never shown
    * ([[outcome]]). Not [[it.evadid.vm.execution.ProgramExecutionRecord.failure]]: a preview names the call it ran
    * (`main()`) and suggests the likely cause (an endless loop), which a console's generic reason cannot.
    */
  def incomplete(outcome: ExecutionOutcome, text: LanguageMapContentId => Signal[String],
      failed: LanguageMapContentId = InteractionEditorLabel.ProgramData("Failed"),
      limit: LanguageMapContentId = InteractionEditorLabel.ProgramData("Limit")): Option[Signal[String]] = outcome match {
    case ExecutionOutcome.Failed(message) => Some(problem(failed, message, text))
    case ExecutionOutcome.LimitExceeded | ExecutionOutcome.TimedOut(_) => Some(text(limit))
    case _ => None
  }

  /** Why the run a step panel shows is incomplete ([[incomplete]]), below the panel; nothing for a complete run. */
  def problemLine(latest: Signal[LatestResult[?, ProgramRunRecord]], text: LanguageMapContentId => Signal[String],
      failed: LanguageMapContentId = InteractionEditorLabel.ProgramData("Failed"),
      limit: LanguageMapContentId = InteractionEditorLabel.ProgramData("Limit")): Modifier[HtmlElement] =
    child.maybe <-- latest.map(_.value.flatMap(shown => incomplete(shown.outcome, text, failed, limit))).distinct
      .map(_.map(problem => p(cls := "step-panel__problem", child.text <-- problem)))

  /** Why a preview shows no complete run, in page words: a run stopped at a part that cannot run as the console words
    * it (`ProgramExecution-StoppedAt`, decision D7 of docs/architecture/messages.md), any other `message` after the `heading`
    * label (e.g. `ProgramData-Failed`).
    */
  def problem(heading: LanguageMapContentId, message: String, text: LanguageMapContentId => Signal[String]): Signal[String] =
    ProgrammingExecutionPanel.stoppedPart(message).fold(text(heading).map(prefix => s"$prefix $message"))(part =>
      text(InteractionEditorLabel.ProgramExecution("StoppedAt")).map(_.filledIn(Seq(part))))
}
