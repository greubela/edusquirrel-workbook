package it.evadid.core.util.logging.derived

import it.evadid.core.util.logging.{Logger, LoggingLevel}

/** Console logger for long-lived components such as caches: prints warnings and errors and retains nothing in
  * memory, unlike the recording [[it.evadid.core.util.logging.BasicLogger]].
  */
final class ConsoleLogger(name: String) extends Logger {
  override def log(msg: String, level: LoggingLevel): Unit =
    if level != LoggingLevel.INFO then println(s"[$name] $level: $msg")

  override def getOut(): String = ""

  override def getErr(): String = ""
}
