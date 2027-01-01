package it.evadid.workbook.interactions.imageMarks

import it.evadid.core.datastructures.geometry.Bounds
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.grading.*
import upickle.default.ReadWriter

import scala.concurrent.Future

/** Grades marks against the `areas` to find when the learner checks, as a multiple choice is graded
  * ([[it.evadid.workbook.interactions.choice.ChoiceGrader]]): a mark outside all areas is wrong and makes the answer
  * incorrect; without one the answer is correct once every area is found, and partially correct before. Several marks in
  * one area count once, and a mark on the edge of two counts for the first. The additional data is the number of areas found, for the feedback text.
  */
case class ImageMarksGrader(areas: Seq[Bounds[Double]]) extends WorkbookInteractionGrader[ImageMarksAnswer, Int] derives ReadWriter {
  def persistedName: String = ImageMarksGrader.codec.persistedName

  override val importance = GradingImportance.REQUIRED_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(answer: ImageMarksAnswer, context: ExecutionContextInformation): Future[Assessment[Int]] = Future {
    val found = answer.marks.map(mark => areas.indexWhere(_.contains(mark.place))).filter(_ >= 0).distinct.size
    val verdict = if answer.marks.isEmpty || ImageMarksGrader.wrongMarks(areas, answer).nonEmpty then Verdict.Incorrect
    else if found == areas.size then Verdict.Correct
    else Verdict.PartiallyCorrect
    Assessment(verdict, None, Some(found))
  }(using context.futureExecutionContext)
}

object ImageMarksGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[ImageMarksGrader] = WorkbookInteractionGrader.codec("ImageMarksGrader")

  /** Indices of the marks outside all `areas`. */
  def wrongMarks(areas: Seq[Bounds[Double]], answer: ImageMarksAnswer): Set[Int] =
    answer.marks.zipWithIndex.collect { case (mark, index) if !areas.exists(_.contains(mark.place)) => index }.toSet
}
