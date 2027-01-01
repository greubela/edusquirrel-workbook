package it.evadid.workbook.reports

import it.evadid.workbook.abstractions.StateReference
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.feedback.FeedbackOutcome
import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.workbook.abstractions.grading.GradingImportance
import it.evadid.workbook.history.InteractionHistory

import java.time.Instant

/** Checks requested by the learner, derived from the grading history of an interaction.
  *
  * A check is an answer that every grader assessed. Only interactions with a grader that runs on request only are
  * checked: their complete assessments stem from the check button, whereas automatically graded interactions
  * assess every edit. A check is passed once every required test passed ([[GradingSummary.Level.passed]]). Assessments with execution errors are no checks, as the learner made no mistake. The parts
  * marked wrong follow the last complete assessment of the current answer either way: a failed check, or the
  * automatic grading of every edit. This is the learner's page; a teacher's unsaved copy of an answer is judged
  * whenever its interaction has graders, whether or not the learner checked (`AnswerBinding.copy` in the client).
  *
  * @param tracked      whether the interaction is checked on request
  * @param failedChecks failed checks before the first passed one (all failed checks while none passed)
  * @param solved       whether a check passed, now or earlier
  * @param assessed     whether a complete assessment judged the current answer, so that its parts not in
  *                     `wrongParts` count as right
  * @param wrongParts   the parts that a failed complete assessment found wrong in the current answer, see
  *                     [[WorkbookInteractionElement.wrongParts]]; empty as soon as the answer changed, until it is
  *                     assessed
  */
final case class CheckReport(tracked: Boolean, failedChecks: Int, solved: Boolean, assessed: Boolean, wrongParts: Set[Int]) {
  /** The checks up to and including the first passed one; those after it do not count. */
  def attempts: Int = failedChecks + (if solved then 1 else 0)
}

object CheckReport {
  val untracked: CheckReport = CheckReport(tracked = false, 0, solved = false, assessed = false, Set.empty)

  private case class Check(answer: StateReference, time: Instant, level: GradingSummary.Level)

  def apply[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], history: InteractionHistory[F]): CheckReport = {
    val graders = interaction.gradingElements
    val optional = graders.map(grader => grader.reference -> (grader.importance == GradingImportance.OPTIONAL_TEST)).toMap
    val references = optional.keySet
    val checks = history.gradingRecords.toSeq.flatMap { (answer, byGrader) =>
      val results = byGrader.view.filterKeys(references).toSeq
      val assessments = results.flatMap((grader, record) => record.outcome match {
        case FeedbackOutcome.Completed(assessment) => Some((optional(grader), assessment.isCorrect))
        case _ => None
      })
      Option.when(references.nonEmpty && results.map(_._1).toSet == references && assessments.size == results.size)(
        Check(answer, results.map(_._2.time).reduce((a, b) => if a.isAfter(b) then a else b), GradingSummary.Level.of(assessments)))
    }
    val current = history.latestAnswer.map(_.value)
    def ofCurrent(of: Seq[Check]) = current.filter(answer => of.exists(_.answer == history.referenceOf(answer)))
    val assessed = ofCurrent(checks).nonEmpty
    val wrongParts = ofCurrent(checks.filterNot(_.level == GradingSummary.Level.Correct)).toSeq.flatMap(interaction.wrongParts).toSet
    if !graders.exists(_.runningBehavior == FeedbackRunningBehavior.RUN_ONLY_MANUALLY) then
      untracked.copy(assessed = assessed, wrongParts = wrongParts)
    else {
      val (passed, failed) = checks.partition(_.level.passed)
      val firstPassed = passed.map(_.time).reduceOption((a, b) => if a.isBefore(b) then a else b)
      CheckReport(tracked = true, failed.count(check => firstPassed.forall(check.time.isBefore)), passed.nonEmpty, assessed, wrongParts)
    }
  }
}
