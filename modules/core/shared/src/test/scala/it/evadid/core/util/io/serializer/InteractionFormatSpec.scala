package it.evadid.core.util.io.serializer

import it.evadid.core.util.TestResults.orFail

import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.abstractions.InteractionFormat.*
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.*
import munit.FunSuite
import upickle.default.*
import java.time.{LocalDateTime, ZoneOffset}

class InteractionFormatSpec extends FunSuite {
  private val time = LocalDateTime.of(2026, 11, 17, 12, 1, 2, 123456789).toInstant(ZoneOffset.UTC)

  test("every known format has a unique stable name and roundtrips without a workbook") {
    assertEquals(registry.all.map(_.persistedName).distinct.size, registry.all.size)
    registry.all.foreach { format =>
      assertEquals(write[InteractionFormat](format), s"\"${format.persistedName}\"")
      assert(read[InteractionFormat](write[InteractionFormat](format)) eq format)
      val empty = InteractionHistory.empty[format.type](format)
      assertEquals(format.historySerializer.deserialize(format.historySerializer.serialize(empty)), empty)
    }
  }

  test("format codecs preserve their concrete state types") {
    assertEquals(TextInteractionFormat.stateSerializer.deserialize(TextInteractionFormat.stateSerializer.serialize("hello")), "hello")
    assertEquals(LabeledCheckboxInteractionFormat.stateSerializer.deserialize(LabeledCheckboxInteractionFormat.stateSerializer.serialize(true)), true)
  }

  test("different events at the same timestamp survive idempotent envelope merges") {
    val format = TextInteractionFormat
    val first = InteractionHistory.empty(format).addEvent(AnswerChangedEvent[format.type]("a", time, UpdateImportance.MAJOR))
    val second = InteractionHistory.empty(format).addEvent(AnswerChangedEvent[format.type]("b", time, UpdateImportance.MAJOR))
    val a = InteractionHistoryJson.fromHistory(format, first)
    val b = InteractionHistoryJson.fromHistory(format, second)
    assertEquals(a.merge(b).merge(a).typedAs(format).orFail, first.mergeWith(second))
  }

  test("a history of another format replaces the one it is merged into") {
    val text = InteractionHistoryJson.fromHistory(TextInteractionFormat,
      InteractionHistory.empty(TextInteractionFormat).addEvent(AnswerChangedEvent[TextInteractionFormat.type]("a", time, UpdateImportance.MAJOR)))
    val checkbox = InteractionHistoryJson.fromHistory(LabeledCheckboxInteractionFormat, InteractionHistory.empty(LabeledCheckboxInteractionFormat)
      .addEvent(AnswerChangedEvent[LabeledCheckboxInteractionFormat.type](true, time, UpdateImportance.MAJOR)))
    assertEquals(text.merge(checkbox), checkbox)
    assertEquals(checkbox.merge(text), text)
  }

  test("unknown format names, old schemas and incompatible formats fail immediately") {
    intercept[Exception](read[InteractionFormat]("\"unknown-format\""))
    intercept[Exception](TextInteractionFormat.historySerializer.deserialize("{\"historyStates\":{\"events\":[]}}"))
    val envelope = InteractionHistoryJson.fromHistory(TextInteractionFormat, InteractionHistory.empty(TextInteractionFormat))
    assertEquals(envelope.typedAs(LabeledCheckboxInteractionFormat), None)
    intercept[Exception](InteractionHistoryJson.deserialize("{\"format\":\"unknown-format\",\"historyJson\":\"{}\"}"))
    intercept[Exception](InteractionHistoryJson(envelope.format, "invalid").toTyped)
  }
  test("history codecs leave out answers of another format's state type") {
    val valid = InteractionHistory.empty(TextInteractionFormat)
      .addEvent(AnswerChangedEvent[TextInteractionFormat.type]("answer", time, UpdateImportance.MAJOR))
    val encoded = InteractionHistoryJson.fromHistory(TextInteractionFormat, valid)
    val read = encoded.copy(format = LabeledCheckboxInteractionFormat)
    assertEquals((read.toTyped.size, read.unreadableEvents.size), (0, 1))
  }

}
