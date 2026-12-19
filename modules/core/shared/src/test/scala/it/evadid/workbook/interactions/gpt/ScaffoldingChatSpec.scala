package it.evadid.workbook.interactions.gpt

import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import munit.FunSuite

import java.time.Instant

class ScaffoldingChatSpec extends FunSuite {
  private val at = Instant.parse("2026-12-18T12:00:00Z")

  test("the assistant answers when the learner wrote last") {
    val asked = MessengerModel(Nil).addMessage("Wie fange ich an?", MessengerModel.pFallbackStudent, at)
    assert(ScaffoldingChat.awaitsReply(asked))
    assert(!ScaffoldingChat.awaitsReply(asked.addMessage("Lies die Aufgabe noch einmal.", MessengerModel.pWorkbook, at.plusSeconds(1))))
    assert(!ScaffoldingChat.awaitsReply(MessengerModel(Nil)))
  }
}
