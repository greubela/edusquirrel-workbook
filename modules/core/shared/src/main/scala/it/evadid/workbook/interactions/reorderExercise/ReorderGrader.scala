package it.evadid.workbook.interactions.reorderExercise

import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.grading.*
import upickle.default.ReadWriter

import scala.concurrent.Future

private[reorderExercise] object ReorderGrading {
  /** Correct when nothing is [[misplaced]], so the grade and the marked items always agree. */
  def status(order: Seq[Int], constraints: Seq[(Int, Int)]): GradingStatus =
    if misplaced(order, constraints).isEmpty then GradingStatus.Correct else GradingStatus.Incorrect

  /** Items to move for a correct order. With constraints, the items of every violated constraint; otherwise the items
    * outside a longest run that is already in correct relative order, so a single misplaced item does not mark all
    * items it shifted. */
  def misplaced(order: Seq[Int], constraints: Seq[(Int, Int)]): Set[Int] =
    if constraints.nonEmpty then {
      val positions = order.zipWithIndex.toMap
      constraints.filterNot((before, after) => positions(before) < positions(after)).flatMap((a, b) => Seq(a, b)).toSet
    } else order.toSet -- longestIncreasing(order)

  private def longestIncreasing(order: Seq[Int]): Seq[Int] = {
    val runs = order.indices.foldLeft(Vector.empty[Seq[Int]]) { (endingAt, i) =>
      val longest = endingAt.indices.filter(j => order(j) < order(i)).map(endingAt).maxByOption(_.size).getOrElse(Seq.empty)
      endingAt :+ (longest :+ order(i))
    }
    runs.maxByOption(_.size).getOrElse(Seq.empty)
  }
}

/** Whether the order of `itemCount` items is correct: the listed order, or with `orderConstraints` every order that
  * keeps each constraint's first item before its second.
  */
case class ReorderGrader(itemCount: Int, orderConstraints: Seq[(Int, Int)])
  extends WorkbookInteractionGrader[ReorderInteractionState, Unit] derives ReadWriter {
  def persistedName: String = ReorderGrader.codec.persistedName

  override val importance = GradingImportance.REQUIRED_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: ReorderInteractionState, context: ExecutionContextInformation) = Future {
    GradingResult(this, state, ReorderGrading.status(state.sanitized(itemCount), orderConstraints))
  }(using context.futureExecutionContext)
}

object ReorderGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[ReorderGrader] = WorkbookInteractionGrader.codec("ReorderGrader")
}
