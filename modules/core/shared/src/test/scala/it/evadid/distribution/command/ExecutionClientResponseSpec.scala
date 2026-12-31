package it.evadid.distribution.command

import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.distribution.formats.ExecutionClientResponse.*
import it.evadid.core.util.logging.BasicLogger
import java.time.Instant
import munit.FunSuite
import upickle.default.*
import it.evadid.core.util.error.SerializedException

class ExecutionClientResponseSpec extends FunSuite {
  private val time = Instant.parse("2026-11-12T12:00:00Z")
  private val timestamps = ExecutionClientResponseTimestamps(time, time, time)
  private val command = ExecutionCommand("test", ujson.Obj())

  test("a wrong result type identifies the serialized payload and retains the decode error") {
    val response = ExecutionClientResponse.forValue(timestamps, "text", command)
    val failure = response.parse[Int](BasicLogger(), command, time) match {
      case ExecutionInfo.ExecutionFailure(_, _, error) => error
      case other => fail(s"a failure expected, was $other")
    }
    assert(failure.msg.contains("was String"))
    assert(failure.cause.nonEmpty)
  }

  test("successful decoding and existing failures retain their value and identity") {
    val response = ExecutionClientResponse.forValue(timestamps, 42, command)
    assertEquals(response.parse[Int](BasicLogger(), command, time).resultOp, Some(42))
    assert(response.throwIfContainsError eq response)
    val error = SerializedException("database failure")
    val failed = ExecutionClientResponse.forError(timestamps, error, command)
    assert(intercept[SerializedException](failed.throwIfContainsError) eq error)
    assert(failed.parse[Int](BasicLogger(), command, time) match {
      case ExecutionInfo.ExecutionFailure(_, _, kept) => kept eq error
      case _ => false
    })
  }

  test("server and worker failures use the response envelope understood by execution clients") {
    val logger = BasicLogger()
    val response = ExecutionClientResponse.failure(time, "Could not parse command",
      SerializedException("Could not parse command"), Some(command), logger)
    val restored = read[ExecutionClientResponse](write(response))
    assertEquals(restored.receivedExecutionCommand, Some(command))
    assertEquals(restored.timestamps.timestampReceived, time)
    assertEquals(restored.result.left.toOption.map(_.msg), Some("Could not parse command"))
    assert(restored.parse[String](logger, command, time).isInstanceOf[ExecutionInfo.ExecutionFailure[?]])
  }

  private case class FailingResult()

  test("serialization failures return an error envelope with their cause") {
    given ReadWriter[FailingResult] = readwriter[String].bimap(_ => throw IllegalStateException("writer failed"), _ => FailingResult())

    val response = ExecutionClientResponse.forValue(timestamps, FailingResult(), command)
    val error = response.result.left.toOption.get
    assert(error.msg.contains("serialize execution result"))
    assert(error.cause.exists(_.msg == "writer failed"))
    assertEquals(response.receivedExecutionCommand, Some(command))
  }
}
