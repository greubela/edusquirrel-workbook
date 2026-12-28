package it.evadid.workbook.interactions.gpt

import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.interactions.gpt.LLMCommands.MessageHistoryCompletionRequest
import it.evadid.workbook.interactions.gpt.chat.{Message, MessengerModel}

import java.time.Instant

import scala.concurrent.{ExecutionContext, Future}

/** The one way an LLM writes a hint: ask ([[LLMCommands.complete]]), check the answer, and while the check
  * rejects it, ask again with its reasons, up to a limit. What a hint says and how its answer is checked is each kind's
  * own ([[Ask]]); the loop decides neither. A failed request fails the loop's future, so that the scaffolder states the
  * cause ([[it.evadid.workbook.abstractions.scaffolding.WorkbookInteractionScaffolder]]).
  */
object LlmHintLoop {

  /** What a check says of an answer: `Accepted` with what the hint keeps of it, or `Rejected` for `reasons`, of the
    * type the check names them in.
    */
  enum Check[+A, +R] {
    case Accepted(value: A)
    case Rejected(reasons: Seq[R])
  }

  /** One hint to ask for: `system` and `prompt` as the LLM reads them, after `conversation` (what was said before, e.g.
    * a task's chat, sent as the message history); `check` judges each answer, and `retry` writes the next prompt from
    * the last prompt, its rejected answer and the reasons, at most `maxRetries` times; by default it lists the reasons
    * as they print ([[retryPrompt]]).
    */
  final case class Ask[A, R](system: String, prompt: String, check: String => Check[A, R], maxRetries: Int = 0,
      retry: (String, String, Seq[R]) => String = (prompt: String, answer: String, reasons: Seq[R]) =>
        retryPrompt(prompt, answer, reasons.map(_.toString)),
      conversation: MessengerModel = MessengerModel.empty) {
    require(maxRetries >= 0, "A hint cannot be asked a negative number of times again.")
  }

  /** How the loop ended: the `accepted` value, or none with the last check's `reasons`; `conversation` holds the
    * system prompt, the conversation before, then each prompt and each answer in order; `retries` counts the prompts
    * after the first.
    */
  final case class Outcome[A, R](accepted: Option[A], reasons: Seq[R], conversation: MessengerModel, retries: Int)

  /** Asks `ask` with the session's LLM, executor and user of `context`. */
  def run[A, R](ask: Ask[A, R], context: ExecutionContextInformation): Future[Outcome[A, R]] = {
    given ExecutionContext = context.futureExecutionContext

    def attempt(prompt: String, retries: Int, history: MessengerModel): Future[Outcome[A, R]] = {
      val asked = history.addMessage(prompt, MessengerModel.pFallbackStudent)
      LLMCommands.complete(MessageHistoryCompletionRequest(ask.system, asked, context.llmConfiguration, context.user), context.executor)
        .flatMap { answer =>
          val answered = asked.addMessage(answer, MessengerModel.pAgent)
          ask.check(answer) match {
            case Check.Accepted(value) => Future.successful(Outcome(Some(value), Nil, transcript(answered), retries))
            case Check.Rejected(reasons) if retries < ask.maxRetries => attempt(ask.retry(prompt, answer, reasons), retries + 1, answered)
            case Check.Rejected(reasons) => Future.successful(Outcome(None, reasons, transcript(answered), retries))
          }
        }
    }

    def transcript(history: MessengerModel) = MessengerModel(Message(ask.system, MessengerModel.pWorkbook, Instant.EPOCH) +: history.messages)

    attempt(ask.prompt, 0, ask.conversation)
  }

  /** The next prompt after `answer` to `prompt` was rejected for `reasons`: the prompt again, with the rejected answer
    * and what to change.
    */
  def retryPrompt(prompt: String, answer: String, reasons: Seq[String]): String =
    s"""$prompt
       |
       |Your previous answer was rejected:
       |${reasons.map("- " + _).mkString("\n")}
       |
       |Previous answer (do not repeat its mistakes):
       |$answer
       |
       |Write the hint again, following every rule.""".stripMargin
}
