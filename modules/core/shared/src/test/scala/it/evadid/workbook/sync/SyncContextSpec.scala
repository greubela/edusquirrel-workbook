package it.evadid.workbook.sync

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.session.user.UserId

class SyncContextSpec extends munit.FunSuite {
  test("usage matching compares application, workbook and user") {
    val context = SyncContext(Application.Edusquirrel, Some(WorkbookId("scenario")), UserId("student"), "answer_history")
    assert(context.doesMatch(context.toUsageContext))
    assert(!context.doesMatch(context.toUsageContext.copy(userId = UserId("other-student"))))
    assert(!context.doesMatch(context.toUsageContext.copy(programId = Application.UltrichDemo)))
    assert(!context.doesMatch(context.toUsageContext.copy(scenarioId = Some(WorkbookId("other-scenario")))))
    assert(!context.doesMatch(context.toUsageContext.copy(scenarioId = None)))
    assert(context.copy(keyForSerialisation = "another_answer").doesMatch(context.toUsageContext))
  }

  test("a context is saved as the texts of its application, workbook and user; no workbook as [no workbook]") {
    val inWorkbook = SyncContext(Application.Edusquirrel, Some(WorkbookId("MonksWorkbook")), UserId("student"), "answer")
    val demo = UsageContext(Application.UltrichDemo, None, UserId("[demo]"))
    assertEquals(JsonText.write(inWorkbook),
      """{"programId":"edusquirrel","scenarioId":"MonksWorkbook","userId":"student","keyForSerialisation":"answer"}""")
    assertEquals(JsonText.write(demo), """{"programId":"ultrichDemo","scenarioId":"[no workbook]","userId":"[demo]"}""")
    assertEquals(JsonText.read[SyncContext](JsonText.write(inWorkbook)), inWorkbook)
    assertEquals(JsonText.read[UsageContext](JsonText.write(demo)), demo)
    assert(scala.util.Try(JsonText.read[UsageContext]("""{"programId":"other","scenarioId":"x","userId":"u"}""")).isFailure,
      "an unknown application is not read")
  }
}
