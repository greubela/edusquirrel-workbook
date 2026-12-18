package it.evadid.core.util.logging.derived

import it.evadid.core.util.time.InfoUtil
import it.evadid.core.util.logging.Logger.DerivedLogger
import it.evadid.core.util.logging.{Logger, LoggingLevel}

case class TimeAndNamePrefixedLogger(name: Option[String], underlyingLogger: Logger) extends DerivedLogger {

  override def log(msg: String, loggingLevel: LoggingLevel): Unit = {

    val changed: String = msg.split("\n").filter(_.nonEmpty).map(TimeAndNamePrefixedLogger.prefixLine(name, _, loggingLevel).trim).toList.mkString("\n").trim
    underlyingLogger.log(changed + "\n", loggingLevel)
  }

}

object TimeAndNamePrefixedLogger {

  def prefixName(name: Option[String]): String = name.getOrElse("UnnamedLogger")

  def prefixTime: String = InfoUtil.datetimeFormattedForLog()

  def prefixLine(name: Option[String], msg: String, loggingLevel: LoggingLevel): String = {
    s"[${prefixTime}|$loggingLevel] ${prefixName(name).trim}:    ${msg}"
  }


}