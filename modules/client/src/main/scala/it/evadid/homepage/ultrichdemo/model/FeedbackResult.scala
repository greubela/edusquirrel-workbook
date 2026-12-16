package it.evadid.homepage.ultrichdemo.model

import scala.scalajs.js

trait FeedbackResult {
  val timestampEpochMillis: Long = (new js.Date()).getTime().toLong

  def status: FeedbackStatus
}
