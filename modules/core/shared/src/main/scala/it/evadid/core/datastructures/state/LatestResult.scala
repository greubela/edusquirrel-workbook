package it.evadid.core.datastructures.state

import it.evadid.core.datastructures.language.MessageText

/** The latest result a view shows of a changing state ([docs/project/latest-results-while-typing.md](../../../../../../../../../../docs/project/latest-results-while-typing.md)):
  * `value` was computed for the state `from`; `freshness` says whether that is the current state, derived when the
  * result is selected ([[LatestResult.after]]), never stored. While the current state has no result of its own, a view
  * keeps showing the latest one of an earlier state, outdated with the reason, instead of blanking. Where no state had
  * one yet, `value` is empty and `from` is the current state: the view says why ([[Freshness]]) instead of a result.
  */
final case class LatestResult[S, +A](value: Option[A], from: S, freshness: Freshness)

/** Whether a [[LatestResult]] belongs to the current state. */
enum Freshness {
  /** Computed for the current state. */
  case Current
  /** The current state's result is being computed; the value, if any, is the previous one. */
  case Pending
  /** The current state yields none, for `reason`; the value, if any, is from an earlier state. */
  case Outdated(reason: MessageText)
}

object LatestResult {
  /** The latest result once the current `state` has the status `own`: its own value where it has one (`Right`), else
    * `previous`'s value, pending while `state` is computed and outdated with the reason where it yields none (`Left`, or
    * the computation's failure); without an earlier value, none, with the same freshness. The one rule by which views
    * keep a result.
    */
  def after[S, A](previous: Option[LatestResult[S, A]], state: S, own: Loadable[Either[MessageText, A]]): LatestResult[S, A] = {
    def kept(freshness: Freshness) = previous.filter(_.value.nonEmpty).fold(LatestResult(None, state, freshness))(_.copy(freshness = freshness))

    own match {
      case Loadable.Ready(Right(value)) => LatestResult(Some(value), state, Freshness.Current)
      case Loadable.Ready(Left(reason)) => kept(Freshness.Outdated(reason))
      case failed: Loadable.Failed => kept(Freshness.Outdated(MessageText.Untranslated(failed.message)))
      case Loadable.Pending => kept(Freshness.Pending)
    }
  }
}
