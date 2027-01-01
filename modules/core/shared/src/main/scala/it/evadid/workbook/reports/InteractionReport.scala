package it.evadid.workbook.reports

import it.evadid.workbook.abstractions.{InteractionFormat, ScaffolderReference, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.feedback.FeedbackOutcome
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import it.evadid.workbook.history.{InteractionHistory, InteractionState}

import scala.util.Try

/** What an interaction's history reports about it: the latest answer the learner gave ([[InteractionHistory.latestGiven]],
  * else the interaction's default answer), how its recorded gradings and the hint of each of its scaffolders judged it and
  * the learner's checks. The page's info strips, the review of submitted sessions and the server's submission summary
  * all read it, so that they report the same answer. A report is of the given answer only, never of an earlier one: results of earlier states
  * shown while typing are [LatestResult](docs/project/latest-results-while-typing.md)s.
  *
  * @param unreadable why the history could not be read; the report is then that of the interaction's default answer
  */
final case class InteractionReport[F <: InteractionFormat] private(interaction: WorkbookInteractionElement[F],
    latestGiven: Option[InteractionState[InteractionFormat.State[F]]], grading: GradingSummary, scaffolding: Map[ScaffolderReference, ScaffoldingReport],
    checks: CheckReport, unreadable: Option[Throwable]) {
  def answer: InteractionFormat.State[F] = latestGiven.fold(interaction.defaultValue)(_.value)

  /** Whether the answer differs from the interaction's start: the one check for it, for everything that asks whether the
    * learner changed or answered something. An answer taken back to the start counts as none; what was answered before is
    * read from the history.
    */
  def interacted: Boolean = answer != interaction.defaultValue

  /** Every required test of the answer passed, or answered where there is none ([[GradingSummary.finished]]). */
  def finished: Boolean = grading.finished(interacted)

  /** The tests' level ([[GradingSummary.Level]]) once they assessed the answer, solved ones also if not answered (the
    * default answer may pass); else interacted once answered. Correct by an AI where an AI took part.
    */
  def progress: InteractionProgress = grading.status match {
    case GradingSummary.Status.Assessed(level) if interacted || level.passed => level match {
      case GradingSummary.Level.Incorrect => InteractionProgress.Incorrect
      case GradingSummary.Level.PartiallyCorrect => InteractionProgress.PartiallyCorrect
      case GradingSummary.Level.RequiredCorrect => InteractionProgress.RequiredCorrect
      case GradingSummary.Level.Correct => if grading.correctByAi then InteractionProgress.CorrectByAi else InteractionProgress.Correct
    }
    case _ => if interacted then InteractionProgress.Interacted else InteractionProgress.NotInteracted
  }

  /** What checking the answer offers ([[GradingAction]]). */
  def gradingAction: GradingAction =
    if grading.total == 0 then GradingAction.Unavailable
    else if grading.pending then GradingAction.Running
    else if grading.errors > 0 then GradingAction.RetryErrors
    else if grading.notRequested > 0 then (if interacted then GradingAction.Check else GradingAction.Unavailable)
    else grading.lastResultAt.fold(GradingAction.Check)(GradingAction.Checked(_))
}

object InteractionReport {
  /** The report of `history` on `graders` (by default all of the interaction's; a stage's, [[GradedPart]]); where it, or
    * an answer in it, cannot be read, that of the default answer, with the failure ([[InteractionReport.unreadable]]).
    */
  def of[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], history: Try[InteractionHistory[F]],
      graders: Seq[WorkbookInteractionGrader[InteractionFormat.State[F], InteractionFormat.Grading[F]]]): InteractionReport[F] =
    history.flatMap(readable => Try(read(interaction, readable, graders, None))).fold(
      error => read(interaction, InteractionHistory.empty(interaction.interactionFormat), graders, Some(error)), identity)

  def of[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], history: Try[InteractionHistory[F]]): InteractionReport[F] =
    of(interaction, history, interaction.gradingElements)

  def of[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], history: InteractionHistory[F]): InteractionReport[F] =
    of(interaction, Try(history))

  private def read[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], history: InteractionHistory[F],
                                              graders: Seq[WorkbookInteractionGrader[InteractionFormat.State[F], InteractionFormat.Grading[F]]],
                                              unreadable: Option[Throwable]): InteractionReport[F] = {
    val latestGiven = history.latestGiven
    val answer = latestGiven.fold(interaction.defaultValue)(_.value)
    InteractionReport(interaction, latestGiven,
      GradingSummary(graders, history.gradingForState(graders, answer)),
      interaction.scaffoldingElements.map { scaffolder =>
        val reference = scaffolder.reference
        val current = history.referenceOf(answer)
        reference -> ScaffoldingReport(history.hintForState(reference, answer),
          history.taskHintsOf(reference).flatMap(record => record.outcome match {
            case FeedbackOutcome.Completed(hint) => Some(ScaffoldingReport.Given(hint.text, hint.writtenByLlm, record.time, record.state == current))
            case _ => None
          }),
          ScaffoldingReport.Kind.of(scaffolder))
      }.toMap,
      CheckReport(interaction, history), unreadable)
  }
}
