package it.evadid.workbook.sync

import it.evadid.workbook.session.user.UserId

class SyncContextSpec extends munit.FunSuite {
  test("usage matching compares logical context strings including the user") {
    val context = SyncContext("program", "scenario", UserId("student"), "answer_history")
    assert(context.doesMatch(context.toUsageContext))
    assert(!context.doesMatch(context.toUsageContext.copy(userId = UserId("other-student"))))
    assert(!context.doesMatch(context.toUsageContext.copy(programId = "other-program")))
    assert(!context.doesMatch(context.toUsageContext.copy(scenarioId = "other-scenario")))
    assert(context.copy(keyForSerialisation = "another_answer").doesMatch(context.toUsageContext))
  }
}
