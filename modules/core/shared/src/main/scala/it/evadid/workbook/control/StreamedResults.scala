package it.evadid.workbook.control

import it.evadid.core.datastructures.state.State
import it.evadid.core.datastructures.state.observable.ObservableValue

import java.time.Instant

/** Results that arrive in parts before they are final, keyed by what they are for: each running request buffers its
  * parts here until its owner commits the final result elsewhere (a history) and ends the request. Views show the
  * buffer while a request runs, so the final store never receives partial results. Any feedback that streams, such
  * as annotations and later hints, can keep its running requests here.
  *
  * Each request has its own identity: parts of a request that already ended, or that a newer request for its key
  * replaced, are ignored.
  */
final class StreamedResults[K, A](append: (A, A) => A) {

  import StreamedResults.Running

  private val state = State(Map.empty[K, Running[A]])
  /** Start order; clocks may give requests started together the same time. */
  private val started = State(0L)

  /** Every change of the running requests. */
  def observable: ObservableValue[Map[K, Running[A]]] = state.observable

  def running(key: K): Option[Running[A]] = state.now().get(key)

  def keys: Set[K] = state.now().keySet

  /** Starts a request for `key` with the result `initial`, replacing a running one; the returned request receives
    * parts with [[add]] and ends with [[end]].
    */
  def start(key: K, initial: A, at: Instant = Instant.now()): Running[A] = {
    state.synchronized {
      started.update(_ + 1)
      val request = Running(initial, at, new StreamedResults.Request, started.now())
      state.update(_.updated(key, request))
      request
    }
  }

  /** Whether the request still runs. */
  def isRunning(key: K, request: Running[A]): Boolean = state.now().get(key).exists(_.request eq request.request)

  /** Adds `part` to the request, if it still runs. */
  def add(key: K, request: Running[A], part: A): Unit = state.synchronized {
    state.update(all => all.get(key).filter(_.request eq request.request)
      .fold(all)(current => all.updated(key, current.copy(value = append(current.value, part)))))
  }

  /** Ends the request, if it still runs, and returns what it buffered. */
  def end(key: K, request: Running[A]): Option[A] = state.synchronized {
    val current = state.now().get(key).filter(_.request eq request.request)
    current.foreach(_ => state.update(_ - key))
    current.map(_.value)
  }
}

object StreamedResults {
  /** The identity of one request. */
  final class Request

  /** A running request: what arrived so far, when it started and its place in the order of starts. */
  final case class Running[A](value: A, since: Instant, request: Request, order: Long)
}
