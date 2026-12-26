package it.evadid.workbook.abstractions.grading

import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, FeedbackRunningBehavior}

import java.time.Instant
import scala.concurrent.Future

/** A required check that judges the answer alone, right or wrong, on every change of the answer, so the learner sees
  * the verdict while trying (hash and pixel tasks, see docs/architecture/immediate-verdict-graders.md). The rule is [[isCorrect]].
  */
trait ImmediateVerdictGrader[T] extends WorkbookInteractionGrader[T, Unit] {
  /** Whether `answer` solves the task. */
  def isCorrect(answer: T): Boolean

  override val importance = GradingImportance.REQUIRED_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR
  override val gradingEntity = FeedbackEntity.TestEntity

  final override protected def handleGrading(answer: T, context: ExecutionContextInformation): Future[GradingResult[T, Unit]] =
    Future {
      GradingResult[T, Unit](this, answer, if isCorrect(answer) then GradingStatus.Correct else GradingStatus.Incorrect, None, None,
        Instant.now())
    }(using context.futureExecutionContext)
}
