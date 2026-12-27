package it.evadid.workbook.reports

import it.evadid.workbook.abstractions.grading.*
import GradingImportance.HIDDEN_TEST
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackState}
import it.evadid.workbook.abstractions.FeedbackEntity

/** Shared counts for current-answer feedback; only authored graders are displayed. */
object GradingSummary {
  enum Group {
    case Correct, Incorrect, Pending, Error, NotRequested
  }

  /** The aggregate of an answer's results: not every grader was asked, one runs, one failed, or all assessed it. */
  enum Status derives upickle.default.ReadWriter {
    case NotRequested, Pending, Error
    case Assessed(verdict: Verdict)

    def isCorrect: Boolean = this == Assessed(Verdict.Correct)
  }

  final case class Entry(index: Int, grader: WorkbookInteractionGrader[?, ?], result: Option[GradingResult[?, ?]]) {
    lazy val hidden: Boolean = grader.importance == HIDDEN_TEST
    lazy val group: Group = result.map(_.state) match {
      case None | Some(FeedbackState.NotRequested) => Group.NotRequested
      case Some(FeedbackState.Requested(_) | FeedbackState.Running(_, _)) => Group.Pending
      case Some(FeedbackState.Ended(FeedbackOutcome.Completed(assessment), _)) =>
        if assessment.isCorrect then Group.Correct else Group.Incorrect
      case Some(FeedbackState.Ended(_, _)) => Group.Error
    }

    def executed: Boolean = group != Group.Pending && group != Group.NotRequested
  }

  def apply(graders: Seq[WorkbookInteractionGrader[?, ?]], state: GradedState[?, ?]): GradingSummary = {
    val results = state.graderResultMap.values.filter(_.gradedState == state.state).map(result => result.grader.key -> result).toMap
    GradingSummary(graders.distinctBy(_.key).zipWithIndex.map { (grader, index) =>
      Entry(index + 1, grader, results.get(grader.key))
    })
  }
}

final case class GradingSummary(entries: Seq[GradingSummary.Entry]) {

  import GradingSummary.Group

  private lazy val grouped = entries.groupBy(_.group)
  private lazy val visible = grouped.view.mapValues(_.filterNot(_.hidden)).toMap

  def in(group: Group): Seq[GradingSummary.Entry] = grouped.getOrElse(group, Seq.empty)

  def visibleIn(group: Group): Seq[GradingSummary.Entry] = visible.getOrElse(group, Seq.empty)

  def visibleCount(group: Group): Int = visibleIn(group).size

  lazy val correct: Int = in(Group.Correct).size
  lazy val total: Int = entries.size
  lazy val unavailable: Int = entries.count(entry => Set(Group.Pending, Group.Error, Group.NotRequested)(entry.group))
  lazy val pending: Boolean = in(Group.Pending).nonEmpty
  lazy val errors: Int = in(Group.Error).size
  lazy val notRequested: Int = in(Group.NotRequested).size
  lazy val unfinished: Int = in(Group.Pending).size
  lazy val retries: Int = entries.count(_.result.exists(_.shouldRetry))
  lazy val reliesOnLlm: Boolean = entries.exists(_.result.exists(_.grader.gradingEntity == FeedbackEntity.LlmEntity))

  /** Authored tests, including missing results, determine the aggregate status. */
  lazy val status: GradingSummary.Status =
    if total == 0 || notRequested > 0 then GradingSummary.Status.NotRequested
    else if pending then GradingSummary.Status.Pending
    else if errors > 0 then GradingSummary.Status.Error
    else if correct == total then GradingSummary.Status.Assessed(Verdict.Correct)
    else if correct == 0 then GradingSummary.Status.Assessed(Verdict.Incorrect)
    else GradingSummary.Status.Assessed(Verdict.PartiallyCorrect)

  def score: String = s"$correct / $total"

  /** Finished: the learner answered (`interacted`), and every authored test of that answer passed. */
  def finished(interacted: Boolean): Boolean = interacted && (total == 0 || status == GradingSummary.Status.Assessed(Verdict.Correct))
}
