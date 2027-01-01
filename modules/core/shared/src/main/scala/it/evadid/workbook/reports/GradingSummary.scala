package it.evadid.workbook.reports

import it.evadid.workbook.abstractions.grading.*
import GradingImportance.HIDDEN_TEST
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackState}
import it.evadid.workbook.abstractions.FeedbackEntity

import java.time.Instant

/** Shared counts for current-answer feedback; only authored graders are displayed. */
object GradingSummary {
  enum Group {
    case Correct, Incorrect, Pending, Error, NotRequested
  }

  /** How all tests together judged an answer, from least to most: no required test passed, some did, all required ones
    * did but an optional one did not, or every test passed. A test that judged the answer only partially correct did not
    * pass. Without required tests the required ones count as passed, so that the optional ones decide.
    */
  enum Level derives upickle.default.ReadWriter {
    case Incorrect, PartiallyCorrect, RequiredCorrect, Correct

    /** Every required test passed: the answer counts as solved. */
    def passed: Boolean = this == RequiredCorrect || this == Correct
  }

  object Level {
    /** The level of an answer all tests assessed: for each test its importance and whether it passed. */
    def of(tests: Seq[(GradingImportance, Boolean)]): Level = {
      val (optional, required) = tests.partition(_._1.optional)
      if required.nonEmpty && !required.exists(_._2) then Incorrect
      else if !required.forall(_._2) then PartiallyCorrect
      else if !optional.forall(_._2) then RequiredCorrect
      else Correct
    }
  }

  /** The aggregate of an answer's results: not every grader was asked, one runs, one failed, or all assessed it. */
  enum Status derives upickle.default.ReadWriter {
    case NotRequested, Pending, Error
    case Assessed(level: Level)

    /** Assessed with every required test passed ([[Level.passed]]). */
    def passed: Boolean = this match {
      case Assessed(level) => level.passed
      case _ => false
    }
  }

  final case class Entry(index: Int, grader: WorkbookInteractionGrader[?, ?], result: Option[GradingResult[?, ?]]) {
    lazy val hidden: Boolean = grader.importance == HIDDEN_TEST
    /** Hidden tests are required ones the learner does not see. */
    lazy val optional: Boolean = grader.importance.optional
    /** The test is graded by an AI ([[FeedbackEntity.LlmEntity]]), so its verdict may be mistaken. */
    lazy val byAi: Boolean = grader.gradingEntity == FeedbackEntity.LlmEntity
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

  /** The required tests, hidden ones included; all are checked together with the optional ones. */
  lazy val required: GradingSummary = GradingSummary(entries.filterNot(_.optional))
  /** The optional tests: they colour the result but never keep an answer from being solved. */
  lazy val optional: GradingSummary = GradingSummary(entries.filter(_.optional))

  /** Authored tests, including missing results, determine the aggregate status; its level is [[GradingSummary.Level]]'s. */
  lazy val status: GradingSummary.Status =
    if total == 0 || notRequested > 0 then GradingSummary.Status.NotRequested
    else if pending then GradingSummary.Status.Pending
    else if errors > 0 then GradingSummary.Status.Error
    else GradingSummary.Status.Assessed(GradingSummary.Level.of(entries.map(entry => (entry.grader.importance, entry.group == Group.Correct))))

  /** Every test passed ([[GradingSummary.Level.Correct]]) with an AI taking part ([[GradingSummary.Entry.byAi]]): an
    * AI's verdict may be mistaken, so this is told apart from correct.
    */
  lazy val correctByAi: Boolean = status == GradingSummary.Status.Assessed(GradingSummary.Level.Correct) && entries.exists(_.byAi)

  /** When the latest result of the answer arrived, if any did. */
  lazy val lastResultAt: Option[Instant] = entries.flatMap(_.result.flatMap(_.time)).reduceOption((a, b) => if a.isAfter(b) then a else b)

  def score: String = s"$correct / $total"

  /** Finished: every required test of the answer passed, also of a starting answer (a slideshow seen to its end and back
    * on its first slide); without required tests, once answered (`interacted`).
    */
  def finished(interacted: Boolean): Boolean = if required.total == 0 then interacted else status.passed
}
