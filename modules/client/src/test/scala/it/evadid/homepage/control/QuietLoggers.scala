package it.evadid.homepage.control

import it.evadid.homepage.control.info.HomepageLoggerInfo
import it.evadid.core.util.logging.{BasicLogger, Logger}
import it.evadid.core.util.logging.derived.SyncLogger

/** The page's loggers for a test: [[BasicLogger]]s, which print nothing, so that the warnings of tests that feed
  * malformed data do not flood the output. Pass [[info]] to a [[it.evadid.homepage.control.model.FullInfo]].
  */
object QuietLoggers {
  def info: HomepageLoggerInfo = new HomepageLoggerInfo() {
    override lazy val contentControlLogger: Logger = BasicLogger()
    override lazy val syncControlLogger: SyncLogger = SyncLogger(BasicLogger())
    override lazy val contentStorageLogger: Logger = BasicLogger()
  }
}
