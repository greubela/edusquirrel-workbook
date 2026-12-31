package it.evadid.server

import it.evadid.distribution.command.ExecutionCommand
import it.evadid.server.commands.BackendCommandHandler
import it.evadid.core.util.logging.BasicLogger
import munit.FunSuite

import java.net.InetAddress
import java.time.Instant
import it.evadid.workbook.interactions.gpt.LLMCommands
import it.evadid.workbook.sync.SQLCommands
import scala.concurrent.ExecutionContext

class BackendServerSpec extends FunSuite {
  test("an empty command name fails the returned Future instead of throwing") {
    val commands = BackendCommandHandler(TestServerConfig(), account.SignedTokens("secret"), database.schema.SchemaValidation())
    commands.handleExecution(Instant.parse("2026-01-01T08:00:00Z"), ExecutionCommand("   ", ujson.Obj()), None,
      InetAddress.getLoopbackAddress, BasicLogger()).failed.map { error =>
      assert(error.getMessage.contains("must not be empty"), error.getMessage)
    }(using ExecutionContext.global)
  }

  test("request diagnostics remain bounded and omit values and keys for large or malformed payloads") {
    val feedback = LLMCommands.messageHistoryCompletionCommand.name
    val sync = SQLCommands.bulkStoreToDbCommand.name
    val commands = List(
      ExecutionCommand(feedback, ujson.Obj("prompt" -> "private source", "systemPrompt" -> "private rules", "private key" -> "private value")),
      ExecutionCommand(feedback, ujson.Str("private non-object payload")),
      ExecutionCommand("another-command", ujson.Obj("private key" -> "private value")),
      ExecutionCommand(sync, ujson.Obj("historyJson" -> ("private history" * 100000), "databaseConfig" -> ujson.Obj())))
    commands.foreach { command =>
      val logger = BasicLogger()
      BackendCommandHandler.logReceivedCommand(command, logger)
      assert(logger.getOut().contains(command.name))
      assert(logger.getOut().length < 300)
      assert(!logger.getOut().contains("private"))
      assert(!logger.getErr().contains("private"))
    }
  }

  test("without a database the startup check passes instead of failing") {
    BackendServer.checkBackendDatabase(None, database.schema.SchemaValidation())
  }
}
