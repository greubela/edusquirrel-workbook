package it.evadid.distribution.command

/** A request that its client gave up before it finished, through no fault of its own: the worker it waited on was
  * stopped because another request ran out of time ([[ExecutionTimedOut]]). Sent again, it may succeed.
  */
final class ExecutionInterrupted(val command: String)
  extends RuntimeException(s"$command was interrupted: its worker was stopped")
