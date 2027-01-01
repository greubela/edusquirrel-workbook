package it.evadid.workbook.interactions.clustering

import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.grading.*
import upickle.default.ReadWriter

import scala.concurrent.Future

/** Compares a learner's groups with the `expected` group of each point when the learner checks. Which colour a group has
  * does not matter: the answer is correct when the same points are together and the number of groups is the expected one.
  * It is partially correct while points have no group or more groups are set than there are, but no two points are wrongly
  * together or apart.
  */
case class PointGroupsGrader(expected: Seq[Int]) extends WorkbookInteractionGrader[PointGroupsAnswer, Unit] derives ReadWriter {
  def persistedName: String = PointGroupsGrader.codec.persistedName

  override val importance = GradingImportance.REQUIRED_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(answer: PointGroupsAnswer, context: ExecutionContextInformation): Future[Assessment[Unit]] =
    Future.successful {
      // Each pair of a chosen and an expected group that share a point: a group in two pairs is split or mixed.
      val pairs = answer.assigned.zip(expected).collect { case (Some(chosen), group) => chosen -> group }.distinct
      val matching = pairs.nonEmpty && pairs.map(_._1).distinct.size == pairs.size && pairs.map(_._2).distinct.size == pairs.size
      val complete = answer.withoutGroup == 0 && answer.count == expected.distinct.size
      Assessment(if !matching then Verdict.Incorrect else if complete then Verdict.Correct else Verdict.PartiallyCorrect, None, None)
    }
}

object PointGroupsGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[PointGroupsGrader] = WorkbookInteractionGrader.codec("PointGroupsGrader")
}
