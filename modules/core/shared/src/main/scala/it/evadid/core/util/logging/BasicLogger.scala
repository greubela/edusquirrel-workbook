package it.evadid.core.util.logging

import it.evadid.core.util.logging.LoggingLevel.*

/** Collects messages in memory. Futures log from several threads on the JVM, so every access holds the buffers' lock. */
case class BasicLogger() extends Logger {
  private val out = StringBuilder()
  private val err = StringBuilder()

  def getOut(): String = synchronized(out.toString())

  def getErr(): String = synchronized(err.toString())

  override def log(msg: String, level: LoggingLevel): Unit = synchronized(level.match {
    case INFO => out.append(msg).append("\n")
    case WARN => out.append(msg).append("\n")
    case ERROR => err.append(msg).append("\n")
  })

}

