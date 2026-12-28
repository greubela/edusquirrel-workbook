package it.evadid.workbook.interactions.gpt

import it.evadid.core.datastructures.state.State
import it.evadid.core.util.logging.Logger
import it.evadid.distribution.clients.LocalExecutionClient
import it.evadid.distribution.command.{ExecutionCommand, ExecutionProgress}
import it.evadid.workbook.interactions.gpt.LlmHintLoop.{Ask, Check}
import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import it.evadid.workbook.registry.Commands.given
import it.evadid.workbook.support.TestExecutionContext
import munit.FunSuite

import scala.concurrent.Future
import scala.concurrent.ExecutionContext.Implicits.global

final class LlmHintLoopSpec extends FunSuite {

  /** The LLM double: requests arrive through the real command codec; each answer is the next reply. */
  private class LlmBackend(replies: String*) extends LocalExecutionClient[LLMCommands.MessageHistoryCompletionRequest, String] {
    private val received = State(Vector.empty[LLMCommands.MessageHistoryCompletionRequest])
    private val remaining = State(replies.toList)

    override def canExecuteCommand(command: ExecutionCommand): Boolean = command.name == LLMCommands.messageHistoryCompletionCommand.name

    override protected def rawExecution(logger: Logger, request: LLMCommands.MessageHistoryCompletionRequest, progress: ExecutionProgress): Future[String] = {
      received.update(_ :+ request)
      remaining.now() match {
        case answer :: rest => remaining.set(rest); Future.successful(answer)
        case Nil => Future.failed(IllegalStateException("No reply left."))
      }
    }

    def requests: Vector[LLMCommands.MessageHistoryCompletionRequest] = received.now()
  }

  /** Accepts an answer without the word "solution", rejecting it with a reason otherwise. */
  private val noSolution: String => Check[String] = answer =>
    if answer.contains("solution") then Check.Rejected(Seq("reveals the solution")) else Check.Accepted(answer.trim)

  test("an accepted first answer ends the loop; the conversation holds the system prompt, the prompt and the answer") {
    val backend = LlmBackend(" Look at line 2. ")
    LlmHintLoop.run(Ask("system", "prompt", noSolution, maxRetries = 2), TestExecutionContext(backend)).map { outcome =>
      assertEquals((outcome.accepted, outcome.reasons, outcome.retries), (Some("Look at line 2."), Nil, 0))
      assertEquals(backend.requests.map(request => (request.systemPrompt, request.history.orderedMessages.last.text)), Vector("system" -> "prompt"))
      assertEquals(outcome.conversation.messages.map(message => (message.text, message.author)), Seq(
        "system" -> MessengerModel.pWorkbook, "prompt" -> MessengerModel.pFallbackStudent, " Look at line 2. " -> MessengerModel.pAgent))
    }
  }

  test("a rejected answer is asked again with the reasons, up to the limit; then the loop ends with the last reasons") {
    val backend = LlmBackend("the solution is 3", "here is the solution", "another solution")
    LlmHintLoop.run(Ask("system", "prompt", noSolution, maxRetries = 1), TestExecutionContext(backend)).map { outcome =>
      assertEquals((outcome.accepted, outcome.reasons, outcome.retries), (None, Seq("reveals the solution"), 1))
      assertEquals(backend.requests.size, 2)
      val retried = backend.requests(1).history.orderedMessages.last.text
      assert(retried.startsWith("prompt") && retried.contains("- reveals the solution") && retried.contains("the solution is 3"), retried)
      assertEquals(outcome.conversation.messages.size, 5)
    }
  }

  test("a later accepted answer is kept; the kind's own retry prompt is used and the conversation before is sent as the history") {
    val backend = LlmBackend("the solution", "Try a smaller case.")
    val before = MessengerModel.empty.addMessage("earlier hint", MessengerModel.pAgent)
    val ask = Ask("system", "prompt", noSolution, maxRetries = 3, retry = (prompt, _, reasons) => s"$prompt again: ${reasons.mkString}",
      conversation = before)
    LlmHintLoop.run(ask, TestExecutionContext(backend)).map { outcome =>
      assertEquals((outcome.accepted, outcome.retries), (Some("Try a smaller case."), 1))
      assertEquals(backend.requests(1).history.orderedMessages.last.text, "prompt again: reveals the solution")
      assertEquals(backend.requests.head.history.orderedMessages.map(_.text), Seq("earlier hint", "prompt"))
      assertEquals(outcome.conversation.messages.map(_.text).take(2), Seq("system", "earlier hint"))
    }
  }

  test("a failed request fails the loop") {
    LlmHintLoop.run(Ask("system", "prompt", noSolution), TestExecutionContext(LlmBackend())).failed.map { error =>
      assert(error.getMessage.contains("No reply left."), error.getMessage)
    }
  }
}
