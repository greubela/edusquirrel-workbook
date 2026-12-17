package it.evadid.homepage.ultrichdemo.ui

import com.raquo.laminar.api.L.Var

private[ultrichdemo] final class FeedbackSubmissionTracker:
  import FeedbackSubmissionTracker.{Submission, Tracking}

  private val tracking = Var(Tracking(revision = 0L, lastId = 0L, active = None))

  def begin(): Option[Submission] =
    val current = tracking.now()
    if current.active.nonEmpty then None
    else
      val submission = Submission(current.lastId + 1, current.revision)
      tracking.set(current.copy(lastId = submission.id, active = Some(submission)))
      Some(submission)

  def invalidate(): Unit = tracking.update(current => current.copy(revision = current.revision + 1))

  def finish(submission: Submission): Option[Boolean] =
    val current = tracking.now()
    if !current.active.contains(submission) then None
    else
      tracking.set(current.copy(active = None))
      Some(submission.revision == current.revision)

  def dispose(): Unit = tracking.update(current => current.copy(revision = current.revision + 1, active = None))

private[ultrichdemo] object FeedbackSubmissionTracker:
  final case class Submission private[ui](id: Long, revision: Long)
  private final case class Tracking(revision: Long, lastId: Long, active: Option[Submission])
