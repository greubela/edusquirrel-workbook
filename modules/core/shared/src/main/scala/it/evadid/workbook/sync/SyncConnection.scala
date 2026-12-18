package it.evadid.workbook.sync

import it.evadid.core.util.logging.Logger
import it.evadid.core.util.logging.derived.{PrintToStdLogger, SyncLogger}
import it.evadid.workbook.abstractions.ExecutionContextInformation
import scala.util.Try

/** How a binding reaches its destinations and computes feedback. Credentials belong here: replacing the connection
  * of a binding keeps its sync context and history. The destinations' order is the user's configuration order; the
  * content of an event is loaded from the first one holding it.
  */
final case class SyncConnection(destinations: Seq[SyncInformationWithContext], execution: ExecutionContextInformation,
    logger: SyncLogger) {
  /** Sends the buffered requests of every destination; one that fails to send them is reported and does not keep the
    * others from sending theirs.
    */
  def flush(): Unit = destinations.foreach(destination => Try(destination.handler.flush(true)).failed.foreach(error =>
    logger.logExceptionWarn(s"Could not send the buffered requests to ${destination.syncInformation.syncDestination}", error)))
}

object SyncConnection {
  /** No destinations: the history stays in memory. */
  val offline: SyncConnection = SyncConnection(Seq.empty, ExecutionContextInformation.default,
    SyncLogger(Logger.withNameAndPrefixes(None, PrintToStdLogger.printNothing)))
}
