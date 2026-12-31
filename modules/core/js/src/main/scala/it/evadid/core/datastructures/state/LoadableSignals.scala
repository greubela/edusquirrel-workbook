package it.evadid.core.datastructures.state

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.MessageText

import scala.concurrent.{ExecutionContext, Future}
import scala.util.Success

/** Signals of [[Loadable]] values: the one place that turns futures into what views show while they load. */
object LoadableSignals {

  /** Pending until `future` completes, then its result or failure. */
  def fromFuture[R](future: Future[R])(using ExecutionContext): Signal[Loadable[R]] =
    Signal.fromFuture(future.transform(outcome => Success(Loadable.of(outcome))), Loadable.Pending)

  /** The status of `load`ing the current value of `requests`: pending until its own result arrives, which a newer
    * request supersedes. With `debounceMillis`, loading starts only once the requests have rested that long; the status is
    * pending meanwhile.
    */
  def latestOf[K, R](requests: Signal[K], debounceMillis: Int = 0)(load: K => Future[R])(using ExecutionContext): Signal[Loadable[R]] =
    withRequests(requests, debounceMillis)(load).map(_._2)

  /** The latest result of `load`ing the values of `requests` ([[LatestResult.after]]): the current request's own once
    * it is loaded (`Right`), otherwise the previous one, pending while loading and outdated with the reason where the
    * current request yields none. `None` while there never was a result. `debounceMillis` as for [[latestOf]].
    */
  def latestResultOf[K, A](requests: Signal[K], debounceMillis: Int = 0)(load: K => Future[Either[MessageText, A]])
    (using ExecutionContext): Signal[Option[LatestResult[K, A]]] =
    latest(withRequests(requests, debounceMillis)(load))

  /** The latest result ([[LatestResult.after]]) of `statuses`: each a state with the status of its own result. */
  def latest[K, A](statuses: Signal[(K, Loadable[Either[MessageText, A]])]): Signal[Option[LatestResult[K, A]]] =
    statuses.scanLeft((state, own) => LatestResult.after(None, state, own))((previous, next) => LatestResult.after(previous, next._1, next._2))

  /** The current value of `requests` with the status of loading it ([[latestOf]]). */
  private def withRequests[K, R](requests: Signal[K], debounceMillis: Int)(load: K => Future[R])(using ExecutionContext): Signal[(K, Loadable[R])] = {
    val started = if debounceMillis > 0 then requests.composeChanges(_.debounce(debounceMillis)) else requests
    started.flatMapSwitch(request => fromFuture(load(request)).map(request -> _))
      .combineWith(requests).map((loaded, status, current) => current -> (if loaded == current then status else Loadable.Pending))
  }
}
