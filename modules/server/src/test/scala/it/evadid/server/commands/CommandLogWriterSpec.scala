package it.evadid.server.commands

import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.registry.Commands.given
import it.evadid.core.datastructures.state.State
import it.evadid.workbook.session.user.User
import it.evadid.distribution.command.ExecutionCommand
import it.evadid.workbook.interactions.gpt.LLMCommands
import it.evadid.workbook.interactions.gpt.LLMCommands.MessageHistoryCompletionRequest
import it.evadid.workbook.interactions.gpt.LlmConfiguration
import it.evadid.server.database.JdbcFakes.{Rows, fake}
import it.evadid.server.events.llm.LlmCompletion.TokenUsage
import it.evadid.core.util.logging.BasicLogger
import java.net.InetAddress
import java.sql.{Connection, PreparedStatement}
import java.time.Instant
import scala.util.Success
import upickle.default.{read, writeJs}

class CommandLogWriterSpec extends munit.FunSuite {
  /** The generated key the fixture reports for inserted rows. */
  private val generatedKey = 42L

  /** Records each update's parameters (numbers as text) and reports `rows` changed rows. */
  private def logConnection(rows: Int): (Connection, State[Vector[Map[Int, String]]]) = {
    val parameters = State(Map.empty[Int, String])
    val writes = State(Vector.empty[Map[Int, String]])
    val statement = fake(classOf[PreparedStatement]) { (method, args) =>
      method match {
        case "setString" => parameters.update(_ + (args(0).asInstanceOf[Integer].intValue -> args(1).asInstanceOf[String])); null
        case "setLong" => parameters.update(_ + (args(0).asInstanceOf[Integer].intValue -> args(1).toString)); null
        case "getGeneratedKeys" => Rows(Seq(Seq("key" -> generatedKey))).resultSet
        case "executeUpdate" => writes.update(_ :+ parameters.now()); Int.box(rows)
        case "clearParameters" => parameters.set(Map.empty); null
        case "close" => null
        case other => throw new UnsupportedOperationException(other)
      }
    }
    val connection = fake(classOf[Connection]) { (method, _) =>
      method match {
        case "prepareStatement" => statement
        case other => throw new UnsupportedOperationException(other)
      }
    }
    connection -> writes
  }

  /** Logs `command` for `user` through a connection whose update reports `rows` changed rows; returns the writes,
    * the logger and the key of a row to update later. */
  private def loggedRow(command: ExecutionCommand, rows: Int, user: Option[User] = None): (Vector[Map[Int, String]], BasicLogger, Option[Long]) = {
    val (connection, writes) = logConnection(rows)
    val logger = BasicLogger()
    val log = command.storeLogIntoTable.getOrElse(fail("the command has no log"))
    val key = CommandLogWriter.insert(log, command,
      CommandAccess.RequestContext(Instant.parse("2026-10-17T10:00:00Z"), InetAddress.getLoopbackAddress, user), logger, connection)
    (writes.now(), logger, key)
  }

  private def logged(command: ExecutionCommand, rows: Int, user: Option[User] = None): (Vector[Map[Int, String]], BasicLogger) = {
    val (writes, logger, _) = loggedRow(command, rows, user)
    writes -> logger
  }

  private val learner = User("Learner", UserId("user-learner"), "learner@example.invalid")

  test("feedback command logs store the request and the verified account, without the API key") {
    val prompt = "learner source Grüße\nreturn a + b;"
    val system = "feedback instructions"
    val configuration = LlmConfiguration("https://llm.example", "model", Some("private-api-key"), Some(256))
    val request = MessageHistoryCompletionRequest.of(prompt, system, Some(configuration), user = Some(learner))
    val command = ExecutionCommand(LLMCommands.messageHistoryCompletionCommand.name,
      writeJs(request).obj.addOne("private-unknown-key" -> ujson.Str("private-extra-value")))
    val original = ujson.write(command.json)
    val (writes, logger, key) = loggedRow(command, 1, Some(learner))
    assertEquals(key, Some(generatedKey))
    val stored = writes.head
    assertEquals(stored(7), learner.id.text)
    val payload = ujson.read(stored(4))
    assertEquals(payload("name").str, command.name)
    assertEquals(read[MessageHistoryCompletionRequest](payload("json")), request.copy(llmConfiguration = Some(configuration.copy(apiKey = None))))
    assertEquals(stored(3), command.name)
    assertEquals(stored(5), learner.id.text)
    assertEquals(stored(6), InetAddress.getLoopbackAddress.getHostAddress)
    assertEquals(ujson.write(command.json), original)
    List("private-api-key", "private-unknown-key", "private-extra-value").foreach(secret => assert(!stored(4).contains(secret)))
    List(prompt, system, "private").foreach { secret =>
      assert(!logger.getOut().contains(secret))
      assert(!logger.getErr().contains(secret))
    }
  }

  test("feedback command logs keep a local account in the payload and name the Anonymous user as userid") {
    val local = User.createNewUser("Local Learner", "local@example.invalid")
    val request = MessageHistoryCompletionRequest.of("prompt", "system", user = Some(local))
    val (writes, _) = logged(ExecutionCommand(LLMCommands.messageHistoryCompletionCommand.name, writeJs(request)), 1)
    assertEquals(writes.head(5), User.Anonymous.id.text)
    assertEquals(writes.head(7), local.id.text)
    assertEquals(read[MessageHistoryCompletionRequest](ujson.read(writes.head(4))("json")), request)
    val (anonymous, _) = logged(ExecutionCommand(LLMCommands.messageHistoryCompletionCommand.name, writeJs(MessageHistoryCompletionRequest.of("prompt", "system"))), 1)
    assertEquals(anonymous.head(5), User.Anonymous.id.text)
    assertEquals(anonymous.head(7), "", "an empty parameter stores NULL")
  }

  test("token counts update the feedback row; unreported counts bind the NULL marker") {
    val (connection, writes) = logConnection(1)
    CommandLogWriter.updateTokens(generatedKey, TokenUsage(Some(120), None), BasicLogger(), connection)
    assertEquals(writes.now(), Vector(Map(1 -> "120", 2 -> "-1", 3 -> generatedKey.toString)))
    val (missing, _) = logConnection(0)
    val logger = BasicLogger()
    CommandLogWriter.updateTokens(generatedKey, TokenUsage(Some(1), Some(2)), logger, missing)
    assert(logger.getOut().nonEmpty, "the failure is reported")
  }

  test("only feedback rows report a key for a later update") {
    val (_, _, key) = loggedRow(ExecutionCommand("another-command", ujson.Obj()), 1)
    assertEquals(key, None)
    val (_, _, failed) = loggedRow(ExecutionCommand(LLMCommands.messageHistoryCompletionCommand.name, writeJs(MessageHistoryCompletionRequest.of("p", "s"))), 0)
    assertEquals(failed, None)
  }

  test("a failed feedback log warns with message lengths only") {
    val command = ExecutionCommand(LLMCommands.messageHistoryCompletionCommand.name,
      writeJs(MessageHistoryCompletionRequest.of("private learner answer", "private instructions")))
    val (_, logger) = logged(command, 0)
    assert(logger.getOut().nonEmpty, "the failure is reported")
    assert(logger.getOut().contains("\"historyLength\":22"))
    assert(!logger.getOut().contains("private"))
    assert(!logger.getErr().contains("private"))
  }

  test("malformed feedback requests store and warn with redacted metadata only") {
    val payloads = List(
      ujson.Str("private raw request"), ujson.Arr("private array item"), ujson.Null,
      ujson.Obj("history" -> ujson.Obj("private nested key" -> "private nested value"),
        "systemPrompt" -> false, "private extra key" -> "private extra value"))
    payloads.foreach { payload =>
      val command = ExecutionCommand(LLMCommands.messageHistoryCompletionCommand.name, payload)
      val original = ujson.write(payload)
      val (writes, logger) = logged(command, 0)
      val expected = ujson.Obj("name" -> command.name, "json" -> ujson.Obj("redacted" -> true,
        "historyLength" -> ujson.Null, "systemPromptLength" -> ujson.Null))
      assertEquals(ujson.read(writes.head(4)), expected)
      assert(logger.getOut().nonEmpty, "the failure is reported")
      assert(!logger.getOut().contains("private"))
      assert(!logger.getErr().contains("private"))
      assertEquals(ujson.write(command.json), original)
    }
  }

  test("logging retains the original payload and failure warning for other commands") {
    val command = ExecutionCommand("another-command", ujson.Obj("prompt" -> "unchanged payload 学校"))
    val (writes, logger) = logged(command, 0)
    assertEquals(writes.head(4), command.toJson)
    assertEquals(CommandLogWriter.payloadForLog(command), command.toJson)
    assert(logger.getOut().contains(command.name) && logger.getOut().contains(command.toJson), logger.getOut())
  }

  test("without a configured database no log is written and the command is not delayed") {
    val command = ExecutionCommand("another-command", ujson.Obj())
    val context = CommandAccess.RequestContext(Instant.now(), InetAddress.getLoopbackAddress, None)
    val written = CommandLogWriter(None).record(command, context, BasicLogger())
    assertEquals(written.value, Some(Success(None)))
  }
}
