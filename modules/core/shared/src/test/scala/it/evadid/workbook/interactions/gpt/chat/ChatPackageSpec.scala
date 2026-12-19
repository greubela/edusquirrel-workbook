package it.evadid.workbook.interactions.gpt.chat

import it.evadid.core.datastructures.language.AppLanguage.German
import it.evadid.core.util.io.serializer.DefaultSerializer
import java.time.{LocalDateTime, ZoneOffset}
import munit.FunSuite
import upickle.default.*

class ChatPackageSpec extends FunSuite {
  private val time = LocalDateTime.of(2025, 1, 1, 12, 0).toInstant(ZoneOffset.UTC)
  private val author = ChatParticipant("Ada", "id", SenderRole.USER, Some(" AD "))

  test("person conversions preserve identity, roles and normalized abbreviations") {
    assertEquals(author.abbreviation, Some("AD"))
    assertEquals(author.toBasic.personId, "id")
    assertEquals(author.toBasic.abbreviation, Some("AD"))
    assertEquals(ChatParticipant("Ada", "id", SenderRole.USER, Some(" ")).abbreviation, None)
    assertEquals(ChatParticipant("Ada", "id", SenderRole.USER, Option(null)).abbreviation, None)
    assertEquals(ChatParticipant("Ada", "id", SenderRole.USER).abbreviation, None)
    assertEquals(SenderRole.allRoles.map(_.llmName), List("user", "user", "assistant", "user"))
  }
  test("adding backdated messages keeps stored conversation order and the original model") {
    val original = MessengerModel(List(Message("later", author, time.plusSeconds(2))))
    val updated = original.addMessage("earlier", author, time)
    assertEquals(updated.messages.map(_.text), List("earlier", "later"))
    assertEquals(original.messages.map(_.text), List("later"))
    assertEquals(updated.addMessage(Message("middle", author, time.plusSeconds(1))).messages.map(_.text), List("earlier", "middle", "later"))
  }
  test("scaffolding omits whitespace-only answers but retains nonblank answers and all hints") {
    val empty = MessengerModel.getScaffoldingInitMessage(author, "exercise", " \t\n ", List("hint1", "hint2"), German)
    assert(!empty.messages.exists(_.author.personId == author.personId))
    assert(empty.messages.exists(_.text == "@assistant: hint1"))
    assert(empty.messages.exists(_.text == "@assistant: hint2"))
    assert(empty.messages.last.text.contains(German.name))
    val filled = MessengerModel.getScaffoldingInitMessage(author, "exercise", " answer ", Nil, German)
    assertEquals(filled.messages.last.text, " answer ")
    assertEquals(filled.messages.last.author, author)
    val escaped = MessengerModel.getScaffoldingInitMessage(author, "exercise", "\\s", Nil, German)
    assertEquals(escaped.messages.last.text, "\\s")
  }
  test("default message codecs use the existing application wire format") {
    val message = Message("\"Grüße\"\n", author, time)
    val model = MessengerModel(List(message))
    assertEquals(read[MessengerModel](write(model)), model)
    val restored = read[MessengerModel](write(model))
    assertEquals(restored.messages.head.text, message.text)
    assertEquals(restored.messages.head.timestamp, time)
    assertEquals(restored.messages.head.author.toBasic, author.toBasic)
    assertEquals(write(restored), write(model))
    val single = read[Message](write(message))
    assertEquals(single.author.toBasic, author.toBasic)
    assertEquals(single.timestamp, time)
  }
  test("a message writes its author as a JSON object") {
    val json = writeJs(Message("text", author, time))
    assertEquals(json("author"), ujson.Obj("name" -> "Ada", "personId" -> "id", "role" -> "USER", "abbreviation" -> "AD"))
    assertEquals(read[ChatParticipant](json("author")), author)
  }
  test("fresh messages explicitly persist their timestamps") {
    val message = Message("Fresh feedback", author)
    val json = writeJs(message)
    assertEquals(json("timestamp").str, DefaultSerializer.instantText(message.timestamp))
    assertEquals(read[Message](json), message)
  }
}
