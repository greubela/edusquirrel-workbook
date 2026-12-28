package it.evadid.workbook.interactions.gpt

import it.evadid.workbook.interactions.gpt.LLMCommands.MessageHistoryCompletionRequest
import it.evadid.workbook.interactions.gpt.chat.{Message, MessengerModel}
import munit.FunSuite
import java.time.Instant
import scala.util.Try
import upickle.default.*

class MessageHistoryCompletionRequestSpec extends FunSuite {
  /** The exception and its causes; upickle may wrap the rejection with the JSON path. */
  private def chain(error: Throwable): List[Throwable] = Iterator.iterate(error)(_.getCause).takeWhile(_ != null).toList

  private val history = writeJs(MessengerModel(List(Message("private source", MessengerModel.pFallbackStudent, Instant.EPOCH))))

  test("malformed completion requests fail with a fixed message and no payload-bearing cause") {
    val payloads = List(ujson.Obj(), ujson.Obj("history" -> history),
      ujson.Obj("history" -> history, "systemPrompt" -> false),
      ujson.Obj("history" -> history, "systemPrompt" -> ujson.Null),
      ujson.Obj("history" -> ujson.Obj("messages" -> ujson.Arr()), "systemPrompt" -> "private instructions"),
      ujson.Obj("history" -> ujson.Str("private source"), "systemPrompt" -> "private instructions"),
      ujson.Obj("history" -> history, "systemPrompt" -> ujson.Obj("private" -> "value")),
      ujson.Str("private non-object source"), ujson.Num(42), ujson.Arr("private array"), ujson.Null)
    payloads.foreach { payload =>
      List(() => read[MessageHistoryCompletionRequest](payload), () => read[MessageHistoryCompletionRequest](ujson.write(payload))).foreach { decode =>
        val causes = chain(Try(decode()).failed.getOrElse(fail(s"decoded ${ujson.write(payload)}")))
        assertEquals(causes.last.getMessage, "Invalid completion request.", ujson.write(payload))
        assert(causes.last.isInstanceOf[IllegalArgumentException])
        assert(!causes.exists(error => Option(error.getMessage).exists(_.contains("private"))), ujson.write(payload))
      }
    }
  }

  test("valid completion requests round-trip, ignoring unknown fields") {
    val request = MessageHistoryCompletionRequest.of("private source 学校", "", None)
    assertEquals(read[MessageHistoryCompletionRequest](write(request)), request)
    val withExtra = ujson.Obj("history" -> history, "systemPrompt" -> "", "private extra key" -> "value")
    assertEquals(read[MessageHistoryCompletionRequest](withExtra).history, read[MessengerModel](history))
  }
}
