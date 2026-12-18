package it.evadid.core.util.logging.derived

import it.evadid.core.util.logging.Logger.DerivedLogger
import it.evadid.core.util.logging.LoggingLevel.*
import it.evadid.core.util.logging.{Logger, LoggingLevel}

case class PrintToStdLogger(underlyingLogger: Logger, printMap: Map[LoggingLevel, Boolean] = PrintToStdLogger.printEverything) extends DerivedLogger {

  override def log(msg: String, level: LoggingLevel): Unit = {
    if (printMap(level)) print(msg)
    underlyingLogger.log(msg, level)
  }
}

case object PrintToStdLogger {

  val printError: Map[LoggingLevel, Boolean] = Map(
    INFO -> false,
    WARN -> false,
    ERROR -> true
  )

  val printWarnAndError: Map[LoggingLevel, Boolean] = Map(
    INFO -> false,
    WARN -> true,
    ERROR -> true
  )

  val printEverything: Map[LoggingLevel, Boolean] = Map(
    INFO -> true,
    WARN -> true,
    ERROR -> true
  )

  val printNothing: Map[LoggingLevel, Boolean] = Map(
    INFO -> false,
    WARN -> false,
    ERROR -> false
  )

}
