package it.evadid.core.util.logging.derived

import it.evadid.core.util.logging.Logger.DerivedLogger
import it.evadid.core.util.logging.LoggingLevel.*
import it.evadid.core.util.logging.{Logger, LoggingLevel}

case class SyncLogger(underlyingLogger: Logger, namedSyncDest: Option[String] = None) extends DerivedLogger {

  def forSyncDest(name: String): SyncLogger = SyncLogger(underlyingLogger, Some(name))

  private def prefixArrow(level: LoggingLevel, isOutgoingOption: Option[Boolean]): String = {
    val mark = level match {
      case INFO => "-"
      case WARN => "?"
      case ERROR => "|"
    }
    isOutgoingOption match {
      case None => s"--$mark--"
      case Some(true) => s"-$mark->>"
      case Some(false) => s"<<-$mark-"
    }
  }

  private lazy val syncDestStr = namedSyncDest.map(str => s" to '$str'").getOrElse("")

  def log(msg: String, level: LoggingLevel, isOutgoingOption: Option[Boolean]): Unit = {
    underlyingLogger.log(s"[SyncLogger@${TimeAndNamePrefixedLogger.prefixTime}] Sync$syncDestStr ${prefixArrow(level, isOutgoingOption)} $level: $msg\n", level)
  }

  override def log(msg: String, level: LoggingLevel): Unit = log(msg, level, None)

  def logException(ignoredBecause: String, err: Throwable, isOutgoingOption: Option[Boolean], level: LoggingLevel = WARN): Unit = {
    log(exceptionToString(Some(ignoredBecause), err), level, isOutgoingOption)
  }

}
