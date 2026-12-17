package it.evadid.workbook.interactions.basic

import it.evadid.core.datastructures.language.WorkbookContent
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.basic.TextInteraction.TextCheck
import upickle.default.ReadWriter

import java.time.Instant
import scala.concurrent.Future

/** Checks a text on request against its accepted spellings ([[AcceptedAnswers]]); the check's explanation, if any, is
  * the feedback whether the text is right or wrong.
  */
case class TextAnswerGrader(check: TextCheck) extends WorkbookInteractionGrader[String, Unit] derives ReadWriter {
  def persistedType: String = TextAnswerGrader.codec.persistedType

  override val importance = GradingImportance.REQUIRED_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: String, context: ExecutionContextInformation) = Future {
    val status = if AcceptedAnswers.accepts(check.accepted, state) then GradingStatus.Correct else GradingStatus.Incorrect
    GradingResult(this, state, status, check.explanation.map(WorkbookContent(_)), None, Instant.now())
  }(using context.futureExecutionContext)
}

object TextAnswerGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[TextAnswerGrader] = WorkbookInteractionGrader.codec("TextAnswerGrader")
}
