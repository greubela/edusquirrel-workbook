package it.evadid.workbook.sync

import it.evadid.workbook.session.user.UserId
import it.evadid.core.util.io.Serializer
import upickle.ReadWriter
import upickle.default.*

case class SyncContext(
    programId: String,
    scenarioId: String,
    userId: UserId,
    keyForSerialisation: String
) derives ReadWriter {


  def toUsageContext: UsageContext = UsageContext(programId, scenarioId, userId)

  def doesMatch(usageContext: UsageContext): Boolean = {
    toUsageContext == usageContext
  }

}

object SyncContext {

  def serializer: Serializer[SyncContext] = Serializer.fromUpickleJson[SyncContext]

}


