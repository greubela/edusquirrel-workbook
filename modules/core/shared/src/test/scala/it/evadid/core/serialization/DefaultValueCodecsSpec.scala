package it.evadid.core.serialization

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.sync.*
import it.evadid.core.util.io.CodecLaws.assertRoundTrips
import munit.FunSuite
import upickle.default.*

import it.evadid.workbook.abstractions.InteractionFormat.*
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.serialization.WorkbookElementSerializable

class DefaultValueCodecsSpec extends FunSuite {
  test("all built-in event sync strategy variants have default codecs") {
    List[EventSyncStrategy](EventSyncStrategy.SYNC_EVERYTHING, EventSyncStrategy.SYNC_SETTLED, EventSyncStrategy.SYNC_LAST).foreach(assertRoundTrips(_))
  }
  test("sync contexts and caches expose default codecs without private imports") {
    val usage = UsageContext(Application.Edusquirrel, Some(WorkbookId("scenario")), UserId("user"))
    val sync = usage.toSyncContext("variable")
    assertRoundTrips(usage)
    assertRoundTrips(sync)
    val history = write(InteractionHistory.empty(TextInteractionFormat))
  }
  test("registry descriptors have a default codec") {
    val descriptor = WorkbookElementSerializable(ElementId("id"), "TextInteraction", Map("value" -> ujson.Str("x")))
    assertRoundTrips(descriptor)
  }

  test("chat value models and every sender role have default codecs") {
    import it.evadid.workbook.interactions.gpt.chat.*
    SenderRole.allRoles.foreach(assertRoundTrips(_))
    val basic = ChatParticipant.BasicPerson("Ada", "id", SenderRole.USER, Some("AD"))
    val serializable = ChatParticipant.BasicPerson("Agent", "agent", SenderRole.AGENT, Some("AI"))
    assertRoundTrips(basic)
    assertRoundTrips(serializable)
    assertEquals(basic.toBasic.abbreviation, basic.abbreviation)
    assertEquals(serializable.toBasic.abbreviation, Some("AI"))
  }
}
