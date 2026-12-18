package it.evadid.homepage.control

import it.evadid.homepage.control.info.HomepageLoggerInfo
import it.evadid.core.util.logging.{BasicLogger, Logger}
import it.evadid.core.util.logging.derived.SyncLogger

/** The page's loggers as [[BasicLogger]]s, so that a test reads what a control reported; pass [[info]] to a
  * [[it.evadid.homepage.control.model.FullInfo]].
  */
final class RecordingLoggers {
  val content: BasicLogger = BasicLogger()
  val sync: BasicLogger = BasicLogger()
  val storage: BasicLogger = BasicLogger()

  val info: HomepageLoggerInfo = new HomepageLoggerInfo() {
    override lazy val contentControlLogger: Logger = content
    override lazy val syncControlLogger: SyncLogger = SyncLogger(sync)
    override lazy val contentStorageLogger: Logger = storage
  }
}

object RecordingLoggers {
  /** Whether `logger` reported recovering by `what` through `logExceptionWarn`, which [[BasicLogger]] keeps with the
    * other warnings.
    */
  def recovered(logger: Logger, what: String): Boolean = logger.getOut().contains(s"Recovered from exception by: $what")
}
