package it.evadid.core.datastructures.state

import it.evadid.core.datastructures.language.MessageText

/** The latest result a view shows of a changing state ([docs/project/latest-results-while-typing.md](../../../../../../../../../../docs/project/latest-results-while-typing.md)):
  * `value` was computed for the state `from`; `freshness` says whether that is the current state, derived when the
  * result is selected ([[LatestResult.after]]), never stored. While the current state has no result of its own, a view
  * keeps showing the latest one of an earlier state, outdated with the reason, instead of blanking.
  */
final case class LatestResult[S, +A](value: A, from: S, freshness: Freshness)

/** Whether a [[LatestResult]] belongs to the current state. */
enum Freshness {
  /** Computed for the current state. */
  case Current
  /** The current state's result is being computed; the value is the previous one. */
  case Pending
  /** The current state yields none, for `reason`; the value is from an earlier state. */
  case Outdated(reason: MessageText)
}

object LatestResult {
  /** The latest result once the current `state` has the status `own`: its own value where it has one (`Right`), else
    * `previous`, pending while `state` is computed and outdated with the reason where it yields none (`Left`, or the
    * computation's failure). `None` only while there never was a result. The one rule by which views keep a result.
    */
  def after[S, A](previous: Option[LatestResult[S, A]], state: S, own: Loadable[Either[MessageText, A]]): Option[LatestResult[S, A]] =
    own match {
      case Loadable.Ready(Right(value)) => Some(LatestResult(value, state, Freshness.Current))
      case Loadable.Ready(Left(reason)) => previous.map(_.copy(freshness = Freshness.Outdated(reason)))
      case failed: Loadable.Failed => previous.map(_.copy(freshness = Freshness.Outdated(MessageText.Untranslated(failed.message))))
      case Loadable.Pending => previous.map(_.copy(freshness = Freshness.Pending))
    }
}
