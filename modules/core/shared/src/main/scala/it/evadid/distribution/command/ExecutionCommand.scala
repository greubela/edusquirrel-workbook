package it.evadid.distribution.command

import it.evadid.core.util.io.JsonText
import it.evadid.distribution.command.CommandLog

import scala.util.Try
import upickle.default.*

case class ExecutionCommand(name: String, json: ujson.Value) derives ReadWriter {
  lazy val toJson: String = JsonText.write(this)

  // Policies are the registry's (`ExecutionCommandFactory`), never supplied in the wire payload.
  def stripPrivacySensitiveInformation()(using registry: CommandRegistry): ExecutionCommand =
    registry.forName(name).fold(this)(_.stripPrivacySensitiveInformation(this))

  /** The copy stored in the command's audit table (see `ExecutionCommandFactory.commandLogFilter`). */
  def forCommandLog()(using registry: CommandRegistry): ExecutionCommand =
    registry.forName(name).fold(this)(_.forCommandLog(this))

  def requiresLogin(using registry: CommandRegistry): Boolean = registry.forName(name).exists(_.requiresLogin)

  def storeLogIntoTable(using registry: CommandRegistry): Option[CommandLog] =
    registry.forName(name).map(_.storeLogIntoTable).getOrElse(Some(CommandLog.CommandAudit))
}

object ExecutionCommand {

  def fromJson(json: String): ExecutionCommand = JsonText.read(json)

  def tryParse(json: String): Try[ExecutionCommand] = Try {
    fromJson(json)
  }

}
