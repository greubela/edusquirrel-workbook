package it.evadid.vm.execution

import it.evadid.vm.execution.python.ProgramLogEvent

/** What every recorded run of a program shares, whatever engine ran it ([[ProgramRun]] statically,
  * [[it.evadid.vm.execution.python.ProgramTrace]] and [[it.evadid.vm.execution.python.ProgramSteps]] in Pyodide): where
  * it started, how it ended and its console log, which a console shows alike for each.
  */
trait ProgramExecutionRecord {
  def entry: ProgramEntry

  def outcome: ExecutionOutcome

  def log: Vector[ProgramLogEvent]

  def completed: Boolean = outcome == ExecutionOutcome.Completed

  /** Why the run did not complete, none for a completed run. */
  def failure: Option[String] = ProgramExecutionRecord.failure(outcome)
}

object ProgramExecutionRecord {
  /** The reason a run that ended with `outcome` did not complete, in words for any engine. */
  def failure(outcome: ExecutionOutcome): Option[String] = outcome match {
    case ExecutionOutcome.Completed => None
    case ExecutionOutcome.Unrunnable(reason) => Some(reason)
    case ExecutionOutcome.Failed(reason) => Some(reason)
    case ExecutionOutcome.TimedOut(reason) => Some(reason)
    case ExecutionOutcome.LimitExceeded => Some("The program exceeded its limits and was stopped.")
    case ExecutionOutcome.Cancelled => Some("The run was stopped.")
  }
}
