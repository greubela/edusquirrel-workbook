package it.evadid.workbook.interactions.basic

import it.evadid.core.datastructures.number.NumberMode
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.basic.TextInteraction.TextCheck
import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import upickle.default.ReadWriter

import scala.concurrent.Future

/** Checks a text on request against its accepted answers ([[AcceptedAnswers]]), reading numbers in `mode` (a number
  * field's mode; texts hold no numbers); the check's explanation, if any, is
  * the feedback of a right answer only, since it gives the solution away. A wrong answer gets the hint cards instead.
  */
case class TextAnswerGrader(check: TextCheck, mode: NumberMode = NumberMode.Decimal) extends WorkbookInteractionGrader[String, MessengerModel] derives ReadWriter {
  def persistedName: String = TextAnswerGrader.codec.persistedName

  override protected def identityContent: ujson.Value = AcceptedAnswer.withSpellingsAsTexts(super.identityContent)

  override val importance = GradingImportance.REQUIRED_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: String, context: ExecutionContextInformation) = Future {
    val right = AcceptedAnswers.accepts(check.accepted, state, mode)
    Assessment(if right then Verdict.Correct else Verdict.Incorrect, check.explanation.filter(_ => right).map(WorkbookContent(_)), None)
  }(using context.futureExecutionContext)
}

object TextAnswerGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[TextAnswerGrader] = WorkbookInteractionGrader.codec("TextAnswerGrader")
}
