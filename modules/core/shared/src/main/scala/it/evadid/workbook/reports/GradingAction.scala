package it.evadid.workbook.reports

import java.time.Instant

/** What checking an answer offers ([[InteractionReport.gradingAction]]): nothing without tests or for the starting
  * answer while some test has not judged it, a check for an answer some test has not judged yet, the running check, a retry of the runs that failed, or,
  * once every test judged it, when that was (until the answer changes; also for an AI's assessment).
  */
enum GradingAction {
  case Unavailable, Check, Running, RetryErrors
  case Checked(at: Instant)

  /** Whether the action starts a check: a first one or a retry of the failed runs. */
  def requestable: Boolean = this == Check || this == RetryErrors
}
