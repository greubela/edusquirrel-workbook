package it.evadid.workbook.registry

import it.evadid.distribution.command.{CommandRegistry, ExecutionCommandFactory}
import it.evadid.vm.worker.WorkerCommands
import it.evadid.workbook.interactions.gpt.LLMCommands
import it.evadid.workbook.interactions.qr.QrCommands
import it.evadid.workbook.interactions.sql.SqlEditorCommands
import it.evadid.workbook.session.{MailCommands, SubmissionCommands}
import it.evadid.workbook.session.user.UserCommands
import it.evadid.workbook.sync.SQLCommands

/** Every command the app sends to its backend or worker. Each is declared next to its domain; this is the one list
  * the transport reads their policies from (`given` [[CommandRegistry]]).
  */
object Commands {
  /** The jobs the workbook worker runs. */
  lazy val worker: Seq[ExecutionCommandFactory[?, ?]] = WorkerCommands.all :+ QrCommands.calculateQrCode

  lazy val backend: Seq[ExecutionCommandFactory[?, ?]] = List(
    UserCommands.loginCommand, UserCommands.updateAccountCommand, UserCommands.createAccountCommand, UserCommands.authMailCommand,
    SQLCommands.StoreToDbCommand, SQLCommands.bulkStoreToDbCommand, SQLCommands.fetchHistoryInformationCommand,
    SQLCommands.deleteHistoryEventsCommand, SQLCommands.clearValuesDbCommand, SQLCommands.resetUserHistoriesDbCommand,
    MailCommands.sendMailCommand, SubmissionCommands.submitSessionCommand, LLMCommands.completeLLMCommandFactory,
    LLMCommands.feedbackLlmCommandFactory, SqlEditorCommands.execute)

  given registry: CommandRegistry = CommandRegistry(backend, worker)
}
