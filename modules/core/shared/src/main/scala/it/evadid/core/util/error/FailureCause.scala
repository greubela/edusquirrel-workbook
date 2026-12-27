package it.evadid.core.util.error

import upickle.default.*
import upickle.implicits.key

/** Why a request gave no result, as far as it tells whether trying again helps; set where the failure arises (an
  * execution client, the server's execution response, a missing producer) on the [[SerializedException]] that reports
  * it, so that it survives the wrappers and transports that pass the failure on.
  */
enum FailureCause derives ReadWriter {
  /** The server, worker or LLM did not answer: the network, an HTTP error status, a crashed worker. */
  @key("Unreachable") case Unreachable
  /** No answer arrived in time. */
  @key("TimedOut") case TimedOut
  /** An answer arrived but could not be read, e.g. from a server of another version: reloading the page helps. */
  @key("Unreadable") case Unreadable
  /** Nothing here can produce it: no worker, no producer of the result, no LLM configured. */
  @key("Unavailable") case Unavailable
  /** The producer failed. */
  @key("Internal") case Internal

  /** Whether requesting the result again may give one. */
  def retryHelps: Boolean = this == Unreachable || this == TimedOut
}
