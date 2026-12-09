package it.evadid.distribution.command

import scala.concurrent.duration.FiniteDuration

/** A request did not finish within `limit`; its client stopped it. */
final class ExecutionTimedOut(val command: String, val limit: FiniteDuration)
    extends RuntimeException(s"$command did not finish within ${limit.toCoarsest}")
