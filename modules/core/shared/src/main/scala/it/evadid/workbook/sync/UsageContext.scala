package it.evadid.workbook.sync

import it.evadid.workbook.session.user.UserId
import upickle.default.*

case class UsageContext(programId: String, scenarioId: String, userId: UserId) derives ReadWriter {

  def toSyncContext(key: String): SyncContext = SyncContext(programId, scenarioId, userId, key)

}
