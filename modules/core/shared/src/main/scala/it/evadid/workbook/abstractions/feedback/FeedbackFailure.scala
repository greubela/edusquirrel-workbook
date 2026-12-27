package it.evadid.workbook.abstractions.feedback

import it.evadid.core.util.error.{FailureCause, SerializedException}
import upickle.default.*

/** Why a feedback has no result: the cause, which views name in the learner's language with whether trying again helps,
  * and `detail`, the failure's message with its causes' in English, for the console and an expandable detail. A
  * program's own errors are not failures but values of its run ([[it.evadid.vm.execution.ExecutionOutcome]]).
  */
final case class FeedbackFailure(cause: FailureCause, detail: String) derives ReadWriter {
  /** This failure as an exception, for readers that wait for the feedback's value. */
  def exception: SerializedException = SerializedException.failed(cause, detail)
}

object FeedbackFailure {
  /** The failure `error` describes: the cause its chain states and the message from where it arose
    * ([[SerializedException.statedFailureOf]]), else [[FailureCause.Internal]] and the whole chain's message.
    */
  def of(error: Throwable): FeedbackFailure = SerializedException.statedFailureOf(error) match {
    case Some((cause, stating)) => FeedbackFailure(cause, SerializedException.messageOf(stating))
    case None => FeedbackFailure(FailureCause.Internal, SerializedException.messageOf(error))
  }
}
