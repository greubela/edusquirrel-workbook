package it.evadid.distribution.clients

import it.evadid.core.datastructures.state.State
import it.evadid.distribution.command.ExecutionCommandFactory

import scala.concurrent.Future

/** The tests' one double for whatever executes a command (an LLM, a worker, the server): it receives the requests
  * through the command's real codec, records them in order and answers each with `respond`.
  */
final class ScriptedClient[I, O] private (factory: ExecutionCommandFactory[I, O], respond: I => Future[O]) {
  private val received = State(Vector.empty[I])

  /** The requests received so far, in order. */
  def requests: Vector[I] = received.now()

  val client: ExecutionClient = factory.toLocalExecutionClient { (input, _) =>
    received.update(_ :+ input)
    respond(input)
  }
}

object ScriptedClient {
  def apply[I, O](factory: ExecutionCommandFactory[I, O])(respond: I => Future[O]): ScriptedClient[I, O] =
    new ScriptedClient(factory, respond)

  /** Answers the requests in turn with `replies`; a request after the last reply fails. */
  def replies[I, O](factory: ExecutionCommandFactory[I, O], replies: Either[Throwable, O]*): ScriptedClient[I, O] = {
    val remaining = State(replies.toList)
    ScriptedClient(factory) { _ =>
      remaining.now() match {
        case next :: rest =>
          remaining.set(rest)
          next.fold(Future.failed, Future.successful)
        case Nil => Future.failed(IllegalStateException("No reply left."))
      }
    }
  }
}
