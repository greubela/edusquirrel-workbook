package it.evadid.workbook.interactions.network

import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.grading.{Assessment, GradingImportance, Verdict, WorkbookInteractionGrader}
import upickle.default.ReadWriter

import scala.concurrent.Future

/** The network classifies at least `minimum` (a share from 0 to 1) of `dataset`'s test images correctly
  * ([[NetworkRuns.test]]); a network that does not fit the images does not.
  */
final case class NetworkAccuracyGrader(dataset: NetworkDataset, minimum: Double) extends WorkbookInteractionGrader[NetworkAnswer, Unit]
  derives ReadWriter {
  def persistedName: String = NetworkAccuracyGrader.codec.persistedName

  override val importance = GradingImportance.REQUIRED_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(answer: NetworkAnswer, context: ExecutionContextInformation): Future[Assessment[Unit]] =
    context.networkImages(dataset).map(images => Assessment[Unit](
      if NetworkRuns.test(answer.network, images).exists(_.accuracy >= minimum) then Verdict.Correct else Verdict.Incorrect))(using
      context.futureExecutionContext)
}

object NetworkAccuracyGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[NetworkAccuracyGrader] = WorkbookInteractionGrader.codec("NetworkAccuracyGrader")
}
