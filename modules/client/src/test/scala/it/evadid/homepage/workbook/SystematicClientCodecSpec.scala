package it.evadid.homepage.workbook

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.core.datastructures.geometry.Point
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.TurtleJsxGraphRenderer.LineToRender
import it.evadid.core.util.io.CodecLaws.assertRoundTrips
import munit.FunSuite
import upickle.default.*
import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}
import java.time.{LocalDateTime, ZoneOffset}

class SystematicClientCodecSpec extends FunSuite {
  test("line geometry supplies its numeric context on decode") {
    assertRoundTrips(LineToRender(Point(1.0, 2.0), Point(3.0, 4.0), jump = true))
  }

  test("session export records expose their default codec without eager initialization cycles") {
    import it.evadid.workbook.session.user.*
    import it.evadid.core.datastructures.language.AppLanguage.English
    import it.evadid.core.datastructures.language.LanguageMapContentId
    import it.evadid.workbook.session.SessionData
    import it.evadid.workbook.elements.structure.Workbook
    import it.evadid.workbook.sync.SyncContext
    import it.evadid.workbook.sync.model.InteractionHistoryJson
    import Workbook.WorkbookMetadata
    val user = User("Fixture", UserId("fixture"), "fixture@example.com")
    val workbook = Workbook(WorkbookId("fixture"), WorkbookMetadata(Set(user), Set.empty, LanguageMapContentId("fixture/title"), LanguageConfig(List(English))), Nil)

    val value = SessionData(LocalDateTime.of(2026, 11, 7, 0, 0).toInstant(ZoneOffset.UTC), Map.empty[SyncContext, InteractionHistoryJson], user, Some(UserConfig(Nil, isOnlineAccount = false)),
      AllWorkbookInfo(workbook, WorkbookConfig(None), Map.empty))
    assertRoundTrips(value)
    assertEquals(read[SessionData](write(value)).timestampStorage, value.timestampStorage)
  }
}
