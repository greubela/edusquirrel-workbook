package it.evadid.vm.execution

import upickle.default.ReadWriter
import upickle.implicits.key

/** How a run of a program ended, whatever engine ran it ([[ProgramExecutionRecord]]). Every outcome is the answer's
  * result: a run that ends in any of them completes its annotation. Only a failure of the execution itself (no worker, a
  * harness that answers nonsense) fails the annotation instead, so that a forced request runs it again.
  */
enum ExecutionOutcome derives ReadWriter {
  @key("Completed") case Completed
  /** The program cannot be read or started here, e.g. at a main method it does not have. */
  @key("Unrunnable") case Unrunnable(reason: String)
  /** The program raised an error. */
  @key("Failed") case Failed(message: String)
  /** The run exceeded the interpreter's limits ([[ExecutionLimits]]) and was stopped. */
  @key("LimitExceeded") case LimitExceeded
  /** The run did not finish within its engine's time limit and was stopped; `reason` says which. */
  @key("TimedOut") case TimedOut(reason: String)
  @key("Cancelled") case Cancelled
}

/** The bounds of a static run on the shared interpreter ([[BeProgramInterpreter]]), part of what a run request asks
  * ([[ProgramRunRequest]]).
  */
final case class ExecutionLimits(
    maxSteps: Int = 100000,
    maxCommands: Int = 10000,
    maxCallDepth: Int = 64,
    maxLoopIterations: Int = 10000,
    maxDataCommands: Int = 200000) derives ReadWriter {
  require(maxSteps > 0 && maxCommands >= 0 && maxCallDepth > 0 && maxLoopIterations > 0 && maxDataCommands >= 0,
    "Execution limits must be positive (the command limits may be zero).")
}
