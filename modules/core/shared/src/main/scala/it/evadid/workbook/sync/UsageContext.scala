package it.evadid.workbook.sync

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.session.user.UserId
import upickle.default.*

/** Whose answers in which application, for which workbook (`scenarioId`, none outside a workbook). */
case class UsageContext(programId: Application, scenarioId: Option[WorkbookId], userId: UserId) derives ReadWriter {

  def toSyncContext(key: String): SyncContext = SyncContext(programId, scenarioId, userId, key)

}

object UsageContext {
  /** The saved scenario of a context without a workbook. */
  val NoWorkbook = "[no workbook]"

  /** `scenario` as saved: its workbook's id, else [[NoWorkbook]]. */
  def scenarioText(scenario: Option[WorkbookId]): String = scenario.fold(NoWorkbook)(_.text)

  given scenarioCodec: ReadWriter[Option[WorkbookId]] =
    readwriter[String].bimap(scenarioText, text => Option.when(text != NoWorkbook)(WorkbookId(text)))
}
