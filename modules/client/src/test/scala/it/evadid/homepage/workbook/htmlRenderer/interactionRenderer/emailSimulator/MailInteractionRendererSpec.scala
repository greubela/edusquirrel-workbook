package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.emailSimulator

import it.evadid.workbook.interactions.emailSimulator.*
import munit.FunSuite

import java.time.Instant

class MailInteractionRendererSpec extends FunSuite {
  test("simulator interactions share the same persisted state format") {
    val mail = Mail("m", "a@b.com", "A", "S", "B", None, "date")
    val state = MailEditorState.initial(Seq(mail)).withEvent(OpenMailEvent("m", Instant.parse("2026-11-28T12:00:00Z")))
    val reader = MailInteraction("read", Seq(mail))
    val editor = MailEditor("edit", Seq(mail))
    assertEquals(reader.interactionFormat.stateSerializer.deserialize(editor.interactionFormat.stateSerializer.serialize(state)), state)
  }
}
