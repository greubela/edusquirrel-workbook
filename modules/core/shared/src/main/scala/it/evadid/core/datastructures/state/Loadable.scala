package it.evadid.core.datastructures.state

import it.evadid.core.util.error.SerializedException

import scala.util.{Failure, Success, Try}

/** A value that is loaded or computed asynchronously, as views show it: still pending, ready, or failed. It is a value,
  * not a container: hold it in a `Var`/`Signal` (client) or a [[State]] (core) to observe its changes;
  * `LoadableSignals` (core JS) builds it from futures. The failure keeps its [[it.evadid.core.util.error.FailureCause]],
  * so a view can tell whether trying again helps.
  */
enum Loadable[+R] {
  case Pending extends Loadable[Nothing]
  case Ready[+R](result: R) extends Loadable[R]
  case Failed(error: SerializedException) extends Loadable[Nothing]

  def map[S](f: R => S): Loadable[S] = this match {
    case Ready(result) => Ready(f(result))
    case Pending => Pending
    case failed: Failed => failed
  }

  def flatMap[S](f: R => Loadable[S]): Loadable[S] = this match {
    case Ready(result) => f(result)
    case Pending => Pending
    case failed: Failed => failed
  }

  def toOption: Option[R] = this match {
    case Ready(result) => Some(result)
    case _ => None
  }
}

object Loadable {
  extension (failed: Failed) {
    /** The failure's message with its causes', for a view or console that names it. */
    def message: String = SerializedException.messageOf(failed.error)
  }

  def failed(error: Throwable): Loadable[Nothing] = Failed(SerializedException(error))

  /** A failure that only has a reason, such as a program that cannot run. */
  def unavailable(reason: String): Loadable[Nothing] = failed(Exception(reason))

  def of[R](outcome: Try[R]): Loadable[R] = outcome match {
    case Success(result) => Ready(result)
    case Failure(error) => failed(error)
  }
}
