package it.evadid.core.datastructures.state

import com.raquo.laminar.api.L.*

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
  def latestOf[K, R](requests: Signal[K], debounceMillis: Int = 0)(load: K => Future[R])(using ExecutionContext): Signal[Loadable[R]] = {
    val started = if debounceMillis > 0 then requests.composeChanges(_.debounce(debounceMillis)) else requests
    started.flatMapSwitch(request => fromFuture(load(request)).map(request -> _))
      .combineWith(requests).map((loaded, status, current) => if loaded == current then status else Loadable.Pending)
  }

  /** `view` of the latest ready result in `status`: kept while the next one is pending, `empty` after a failure. */
  def lastReady[R, A](status: Signal[Loadable[R]], empty: A)(view: R => A): Signal[A] = {
    def step(last: A, next: Loadable[R]): A = next match {
      case Loadable.Ready(result) => view(result)
      case Loadable.Pending => last
      case Loadable.Failed(_) => empty
    }

    status.scanLeft(step(empty, _))(step)
  }
}
