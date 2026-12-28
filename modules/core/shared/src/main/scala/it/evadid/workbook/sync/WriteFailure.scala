package it.evadid.workbook.sync

import it.evadid.core.util.error.{FailureCause, SerializedException}

import java.time.Instant

/** A write to a sync destination that failed `at` the given time, and why ([[FailureCause]]). */
final case class WriteFailure(at: Instant, cause: FailureCause)

object WriteFailure {
  /** The failure `error` describes: the cause its chain states ([[SerializedException.statedFailureOf]]), else
    * [[FailureCause.Internal]].
    */
  def of(error: Throwable, at: Instant): WriteFailure =
    WriteFailure(at, SerializedException.statedFailureOf(error).fold(FailureCause.Internal)(_._1))
}
