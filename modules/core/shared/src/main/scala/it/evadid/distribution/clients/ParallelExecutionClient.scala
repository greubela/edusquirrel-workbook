package it.evadid.distribution.clients

import it.evadid.core.datastructures.state.State
import it.evadid.core.util.error.{FailureCause, SerializedException}
import it.evadid.core.util.logging.Logger
import it.evadid.distribution.command.{ExecutionCommand, ExecutionProgress}
import it.evadid.distribution.formats.ExecutionClientResponse

import scala.concurrent.{Future, Promise}

/** Sends each command to one of `clients` that has room, as the page's workers: a client runs at most `perClient`
  * commands at a time, and the first with room that takes the command gets it, so later clients (a worker created on its
  * first request) are used only while the earlier ones are busy. Commands that find none wait here in the order they
  * came, and the next client to finish takes the next one it can run; waiting here costs a command none of its time
  * limit, which its client counts from its start. Failures, time limits and restarts stay with the clients.
  */
final class ParallelExecutionClient(clients: Seq[ExecutionClient], perClient: Int = 1) extends ExecutionClient {
  require(perClient > 0, "Each client must take at least one command")

  private case class Waiting(logger: Logger, command: ExecutionCommand, progress: ExecutionProgress,
      answer: Promise[ExecutionClientResponse])

  /** The commands each client runs, by its position, and those waiting for room. */
  private case class Load(running: Map[Int, Int] = Map.empty, waiting: Vector[Waiting] = Vector.empty) {
    def hasRoom(client: Int): Boolean = running.getOrElse(client, 0) < perClient

    /** The waiting commands that clients with room take now, the load after they started, and the waiting commands no
      * client takes any more (a worker that was closed).
      */
    def assigned: (Load, Vector[(Int, Waiting)], Vector[Waiting]) =
      waiting.foldLeft((copy(waiting = Vector.empty), Vector.empty[(Int, Waiting)], Vector.empty[Waiting])) {
        case ((load, started, refused), next) =>
          clients.indices.filter(clients(_).canExecuteCommand(next.command)) match {
            case Seq() => (load, started, refused :+ next)
            case takers => takers.find(load.hasRoom) match {
              case Some(index) => (load.copy(running = load.running.updated(index, load.running.getOrElse(index, 0) + 1)), started :+ (index -> next), refused)
              case None => (load.copy(waiting = load.waiting :+ next), started, refused)
            }
          }
      }
  }

  private val load = State(Load())

  override def canExecuteCommand(command: ExecutionCommand): Boolean = clients.exists(_.canExecuteCommand(command))

  override def allUnderlyingClients: Seq[ExecutionClient] = clients

  override private[clients] def handleCommandExecution(logger: Logger, command: ExecutionCommand,
      progress: ExecutionProgress): Future[ExecutionClientResponse] = {
    val answer = Promise[ExecutionClientResponse]()
    this.synchronized(load.update(current => current.copy(waiting = current.waiting :+ Waiting(logger, command, progress, answer))))
    dispatch()
    answer.future
  }

  /** Starts the waiting commands that clients with room take. Choosing and reserving are one step: on the JVM, clients
    * finish on several threads (in the browser, the lock costs nothing).
    */
  private def dispatch(): Unit = {
    val (started, refused) = this.synchronized {
      val (after, started, refused) = load.now().assigned
      load.set(after)
      (started, refused)
    }
    refused.foreach(waiting => waiting.answer.failure(
      SerializedException.failed(FailureCause.Unavailable, s"ParallelExecutionClient: no client for command ${waiting.command.name}")))
    started.foreach((index, waiting) => run(index, waiting))
  }

  private def run(index: Int, waiting: Waiting): Unit =
    Future.unit.flatMap(_ => clients(index).handleCommandExecution(waiting.logger, waiting.command, waiting.progress))
      .onComplete { outcome =>
        this.synchronized(load.update(current => current.copy(running = current.running.updated(index, current.running.getOrElse(index, 1) - 1))))
        waiting.answer.complete(outcome)
        dispatch()
      }
}
