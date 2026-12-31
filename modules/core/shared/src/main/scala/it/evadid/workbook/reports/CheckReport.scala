package it.evadid.workbook.reports

import it.evadid.workbook.abstractions.StateReference
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.feedback.FeedbackOutcome
import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.workbook.history.InteractionHistory

import java.time.Instant

/** Checks requested by the learner, derived from the grading history of an interaction.
  *
  * A check is an answer that every grader assessed. Only interactions with a grader that runs on request only are
  * checked: their complete assessments stem from the check button, whereas automatically graded interactions
  * assess every edit. Assessments with execution errors are no checks, as the learner made no mistake. The parts
  * marked wrong follow the last complete assessment of the current answer either way: a failed check, or the
  * automatic grading of every edit. This is the learner's page; a teacher's unsaved copy of an answer is judged
  * whenever its interaction has graders, whether or not the learner checked (`AnswerBinding.copy` in the client).
  *
  * @param tracked      whether the interaction is checked on request
  * @param failedChecks failed checks before the first passed one (all failed checks while none passed)
  * @param assessed     whether a complete assessment judged the current answer, so that its parts not in
  *                     `wrongParts` count as right
  * @param wrongParts   the parts that a failed complete assessment found wrong in the current answer, see
  *                     [[WorkbookInteractionElement.wrongParts]]; empty as soon as the answer changed, until it is
  *                     assessed
  */
final case class CheckReport(tracked: Boolean, failedChecks: Int, assessed: Boolean, wrongParts: Set[Int])

object CheckReport {
  val untracked: CheckReport = CheckReport(tracked = false, 0, assessed = false, Set.empty)

  private case class Check(answer: StateReference, time: Instant, passed: Boolean)

  def apply[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], history: InteractionHistory[F]): CheckReport = {
    val graders = interaction.gradingElements
    val references = graders.map(_.reference).toSet
    val checks = history.gradingRecords.toSeq.flatMap { (answer, byGrader) =>
      val results = byGrader.view.filterKeys(references).toSeq
      val assessments = results.flatMap((_, record) => record.outcome match {
        case FeedbackOutcome.Completed(assessment) => Some(assessment)
        case _ => None
      })
      Option.when(references.nonEmpty && results.map(_._1).toSet == references && assessments.size == results.size)(
        Check(answer, results.map(_._2.time).reduce((a, b) => if a.isAfter(b) then a else b), assessments.forall(_.isCorrect)))
    }
    val failed = checks.filterNot(_.passed)
    val current = history.latestAnswer.map(_.value)
    def ofCurrent(of: Seq[Check]) = current.filter(answer => of.exists(_.answer == history.referenceOf(answer)))
    val assessed = ofCurrent(checks).nonEmpty
    val wrongParts = ofCurrent(failed).toSeq.flatMap(interaction.wrongParts).toSet
    if !graders.exists(_.runningBehavior == FeedbackRunningBehavior.RUN_ONLY_MANUALLY) then
      untracked.copy(assessed = assessed, wrongParts = wrongParts)
    else {
      val firstPassed = checks.filter(_.passed).map(_.time).reduceOption((a, b) => if a.isBefore(b) then a else b)
      CheckReport(tracked = true, failed.count(check => firstPassed.forall(check.time.isBefore)), assessed, wrongParts)
    }
  }
}
