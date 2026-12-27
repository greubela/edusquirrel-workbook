package it.evadid.workbook.review

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat}
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import it.evadid.workbook.reports.GradingSummary
import it.evadid.workbook.sync.model.InteractionHistoryJson

import scala.util.Try

/** How submissions of a workbook are graded (its factory names its scheme): sections of criteria worth points, further answers reported as columns
  * (such as a survey), and the interactions whose answers are graded again before deciding ([[regrade]]).
  */
final case class ReviewScheme(sections: Seq[ReviewSection], details: Seq[ReviewDetail], regrade: Map[ElementId, ReviewRegrade[?]]) {
  lazy val criteria: Seq[ReviewCriterion] = sections.flatMap(_.criteria)
  lazy val points: Int = criteria.map(_.points).sum
  require(criteria.map(_.id).distinct.size == criteria.size, "Criteria need distinct ids")
}

final case class ReviewSection(label: LanguageMapContentId, criteria: Seq[ReviewCriterion])

/** How an answer of `format` is graded again ([[InteractionReview.regrade]]): by those of its interaction's current
  * graders `select` picks, and by `checks`, the review's own graders, which learners never meet ([[ReviewChecks]]).
  */
final case class ReviewRegrade[F <: InteractionFormat](format: F, select: WorkbookInteractionGrader[?, ?] => Boolean,
    checks: Seq[WorkbookInteractionGrader[InteractionFormat.State[F], InteractionFormat.Grading[F]]] = Nil)

/** A criterion is met or not; met, it gives `points`. `decide` tells from the facts of a submission where it can,
  * the reviewer decides the others reading the answers of the interactions `shows` names, and every criterion that
  * shows an answer whose history could not be read ([[ReviewedSubmission.automatic]]).
  */
final case class ReviewCriterion(id: String, label: LanguageMapContentId, points: Int, shows: Seq[ElementId],
    decide: ReviewFacts => Option[Boolean])

/** A further column: a value read from a submission, `None` where it holds none. */
final case class ReviewDetail(label: LanguageMapContentId, value: Submission => Option[ReviewValue])

enum ReviewValue {
  case Number(value: Double)
  case Text(value: String)
}

/** What criteria decide from: a submission and the summaries of its answers graded again ([[ReviewScheme.regrade]]). */
final case class ReviewFacts(submission: Submission, regraded: Map[ElementId, GradingSummary]) {
  def interactions(ids: Seq[ElementId]): Seq[InteractionReview[?]] = ids.flatMap(submission.interaction)

  /** How many of `ids` are finished ([[InteractionReview.finished]]). */
  def finished(ids: Seq[ElementId]): Int = interactions(ids).count(_.finished)

  /** The failed checks of `ids` together ([[InteractionReview.failedChecks]]). */
  def failedChecks(ids: Seq[ElementId]): Int = interactions(ids).map(_.failedChecks).sum

  /** Whether the graders `select` picks passed when `id` was graded again; `None` if it was not, none ran, or one could
    * not judge it (an error, such as a run past its time limit), which leaves the decision to the reviewer.
    */
  def passedAgain(id: ElementId, select: WorkbookInteractionGrader[?, ?] => Boolean): Option[Boolean] = {
    import GradingSummary.Group.{Correct, Incorrect}
    regraded.get(id).map(_.entries.filter(entry => select(entry.grader)))
      .filter(entries => entries.nonEmpty && entries.forall(entry => entry.group == Correct || entry.group == Incorrect))
      .map(_.forall(_.group == Correct))
  }
}

/** The reviewer's decisions: criteria marked met or not by submission and criterion, and a note per submission. A
  * marked criterion overrides what the scheme decided.
  */
final case class ReviewDecisions(marks: Map[(String, String), Boolean], notes: Map[String, String]) {
  def mark(submission: String, criterion: String): Option[Boolean] = marks.get(submission -> criterion)

  def marked(submission: String, criterion: String, met: Option[Boolean]): ReviewDecisions =
    copy(marks = met.fold(marks - (submission -> criterion))(value => marks.updated(submission -> criterion, value)))

  def note(submission: String): String = notes.getOrElse(submission, "")

  def noted(submission: String, text: String): ReviewDecisions =
    copy(notes = if text.trim.isEmpty then notes - submission else notes.updated(submission, text))
}

object ReviewDecisions {
  val empty: ReviewDecisions = ReviewDecisions(Map.empty, Map.empty)
}

/** A submission with the scheme's decisions: what it can decide alone, and the points of each criterion with the
  * reviewer's marks.
  */
final case class ReviewedSubmission(facts: ReviewFacts, scheme: ReviewScheme) {
  def submission: Submission = facts.submission

  def key: String = submission.fileName

  /** With `summary` as the answer of the interaction `id` graded again. */
  def regraded(id: ElementId, summary: GradingSummary): ReviewedSubmission =
    copy(facts = facts.copy(regraded = facts.regraded.updated(id, summary)))

  /** What the scheme decides alone: nothing where a shown answer's history could not be read, as its facts are not
    * the learner's.
    */
  lazy val automatic: Map[String, Option[Boolean]] = scheme.criteria.map(criterion => criterion.id ->
    Option.when(facts.interactions(criterion.shows).forall(_.history.isSuccess))(criterion.decide(facts)).flatten).toMap

  def met(criterion: ReviewCriterion, decisions: ReviewDecisions): Option[Boolean] =
    decisions.mark(key, criterion.id).orElse(automatic(criterion.id))

  def points(criterion: ReviewCriterion, decisions: ReviewDecisions): Option[Int] =
    met(criterion, decisions).map(if _ then criterion.points else 0)

  def total(decisions: ReviewDecisions): Int = scheme.criteria.flatMap(points(_, decisions)).sum

  /** The criteria neither the scheme nor the reviewer decided. */
  def open(decisions: ReviewDecisions): Seq[ReviewCriterion] = scheme.criteria.filter(met(_, decisions).isEmpty)

  /** The answers the scheme grades again ([[ReviewScheme.regrade]]) and that can be ([[InteractionReview.regradable]]),
    * by interaction id; an answer that cannot keeps its criteria open.
    */
  lazy val toRegrade: Seq[(ElementId, ReviewRegrade[?], InteractionReview[?])] =
    scheme.regrade.toSeq.sortBy(_._1).flatMap((id, regrade) => submission.interaction(id).filter(_.regradable(regrade)).map((id, regrade, _)))

  /** With the gradings a saved review holds for it (`saved`, by interaction id; unreadable ones are left out), and the
    * answers still to grade again.
    */
  def withSavedGradings(saved: Map[ElementId, InteractionHistoryJson]): (ReviewedSubmission, Seq[(ElementId, ReviewRegrade[?], InteractionReview[?])]) = {
    val restored = toRegrade.flatMap((id, regrade, answer) => saved.get(id).flatMap(history => Try(answer.regraded(regrade, history)).toOption).map(id -> _))
    (restored.foldLeft(this) { case (before, (id, summary)) => before.regraded(id, summary) },
      toRegrade.filterNot((id, _, _) => restored.exists(_._1 == id)))
  }

  /** The answers graded again, each as the history of its gradings, to save the review ([[ReviewArchive]]). */
  def regradedHistories: Map[ElementId, InteractionHistoryJson] =
    facts.regraded.flatMap((id, summary) => submission.interaction(id).map(answer => id -> answer.regradedHistory(summary)))
}
