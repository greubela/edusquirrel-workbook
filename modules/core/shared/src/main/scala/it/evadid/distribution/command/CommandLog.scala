package it.evadid.distribution.command

/** Where the backend records one row per received command. Each case is a fixed table of the setup script with fixed
  * columns, so the backend writes it with a constant prepared statement.
  */
enum CommandLog {
  /** `commandLog`: `timestamp, origin, type, payload, userid, ipAddress`; `payload` is the command's audit copy
    * (`ExecutionCommandFactory.commandLogFilter`, else privacy-filtered); `userid` is the verified account or Anonymous. */
  case CommandAudit
  /** `syncedLog`: the columns of [[CommandAudit]], for history synchronization commands. */
  case SyncAudit
  /** `feedbackLlmLog`: the columns of [[CommandAudit]] plus `userIdInRequest` (the account the request names, also a
    * local one) and the provider's `inputTokenForRequest`/`outputTokenForRequest`, set by an update once it finished. */
  case FeedbackLlmAudit
  /** `submissionLog`: `timestamp, ipAddress, userid, sessionDataSerialized`, the submitted session without credentials. */
  case SessionSubmission
}
