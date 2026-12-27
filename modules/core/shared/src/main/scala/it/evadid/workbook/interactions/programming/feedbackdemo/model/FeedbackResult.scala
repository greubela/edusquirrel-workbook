package it.evadid.workbook.interactions.programming.feedbackdemo.model

trait FeedbackResult {
  val timestampEpochMillis: Long = System.currentTimeMillis()

  def status: FeedbackStatus
}
