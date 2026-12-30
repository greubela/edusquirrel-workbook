package it.evadid.distribution.command

import it.evadid.core.util.io.JsonText
import scala.util.Try
import upickle.default.{ReadWriter, writeJs}

/** Where a command reports updates before its result, e.g. the log of a running program, and when it `started`: a
  * command that waits for earlier work (a Python job behind others) begins later than it arrives, and its time limit
  * counts from there ([[it.evadid.distribution.clients.WebWorkerExecutionClient]]). Clients pass it along with the
  * command; transports that cannot stream (the HTTP backend) drop the updates, so a command's result must never depend
  * on them.
  */
final case class ExecutionProgress(report: ujson.Value => Unit, started: () => Unit = () => ()) {
  def send[P: ReadWriter](update: P): Unit = report(writeJs(update))
}

object ExecutionProgress {
  val ignored: ExecutionProgress = ExecutionProgress(_ => ())

  /** Receives updates of type `P`; one that does not decode is dropped. */
  def of[P: ReadWriter](receive: P => Unit): ExecutionProgress =
    ExecutionProgress(update => Try(JsonText.read[P](update)).foreach(receive))
}
