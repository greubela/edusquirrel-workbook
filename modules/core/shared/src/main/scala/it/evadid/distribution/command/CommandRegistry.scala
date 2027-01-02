package it.evadid.distribution.command

import scala.concurrent.duration.FiniteDuration

/** The commands an application knows, by name: those its backend runs and those only its worker runs. The transport
  * reads a command's policies (privacy filter, audit log, login) and its destination from it, so it never depends on
  * the commands' domains; the application defines it ([[it.evadid.workbook.registry.Commands]]).
  */
final class CommandRegistry(val backend: Seq[ExecutionCommandFactory[?, ?]], val worker: Seq[ExecutionCommandFactory[?, ?]]) {
  val commands: Seq[ExecutionCommandFactory[?, ?]] = backend ++ worker
  require(commands.map(_.name).distinct.size == commands.size, "command names must be unique")

  private val byName: Map[String, ExecutionCommandFactory[?, ?]] = commands.map(command => command.name -> command).toMap
  private val workerNames: Set[String] = worker.map(_.name).toSet

  def forName(name: String): Option[ExecutionCommandFactory[?, ?]] = byName.get(name)

  /** Whether `name` is a worker job, which the backend does not run. */
  def runsOnWorker(name: String): Boolean = workerNames.contains(name)

  /** How long a worker may run `name` after it started it ([[ExecutionCommandFactory.timeLimit]]). */
  def timeLimit(name: String): FiniteDuration = forName(name).fold(ExecutionCommandFactory.defaultTimeLimit)(_.timeLimit)
}
