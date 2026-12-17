package it.evadid.homepage.ultrichdemo.ui

import munit.FunSuite
import scala.scalajs.js

final class FeedbackSubmissionTrackerSpec extends FunSuite:
  test("a current submission can publish its result") {
    val tracker = new FeedbackSubmissionTracker
    val submission = tracker.begin().get
    assertEquals(tracker.finish(submission), Some(true))
    assert(tracker.begin().nonEmpty)
  }

  test("editing invalidates the result without releasing the running request") {
    val tracker = new FeedbackSubmissionTracker
    val submission = tracker.begin().get
    tracker.invalidate()
    assertEquals(tracker.begin(), None)
    assertEquals(tracker.finish(submission), Some(false))
    val next = tracker.begin().get
    assertEquals(tracker.finish(next), Some(true))
  }

  test("changing away and back does not revive an earlier result") {
    val tracker = new FeedbackSubmissionTracker
    val submission = tracker.begin().get
    tracker.invalidate()
    tracker.invalidate()
    assertEquals(tracker.finish(submission), Some(false))
  }

  test("duplicate completion cannot finish a newer request") {
    val tracker = new FeedbackSubmissionTracker
    val previous = tracker.begin().get
    assertEquals(tracker.finish(previous), Some(true))
    val current = tracker.begin().get
    assertEquals(tracker.finish(previous), None)
    assertEquals(tracker.begin(), None)
    assertEquals(tracker.finish(current), Some(true))
  }

  test("late completion of an invalidated request cannot replace a newer result") {
    val tracker = new FeedbackSubmissionTracker
    val previous = tracker.begin().get
    tracker.invalidate()
    assertEquals(tracker.finish(previous), Some(false))
    val current = tracker.begin().get
    assertEquals(tracker.finish(previous), None)
    assertEquals(tracker.begin(), None)
    assertEquals(tracker.finish(current), Some(true))
    assertEquals(tracker.finish(previous), None)
    assertEquals(tracker.finish(current), None)
  }

  test("invalidation before a submission does not invalidate that new submission") {
    val tracker = new FeedbackSubmissionTracker
    tracker.invalidate()
    tracker.invalidate()
    val submission = tracker.begin().get
    assertEquals(tracker.finish(submission), Some(true))
  }

  test("disposal rejects late results and permits a fresh run") {
    val tracker = new FeedbackSubmissionTracker
    val previous = tracker.begin().get
    tracker.dispose()
    assertEquals(tracker.finish(previous), None)
    val current = tracker.begin().get
    assertEquals(tracker.finish(previous), None)
    assertEquals(tracker.begin(), None)
    assertEquals(tracker.finish(current), Some(true))
  }

final class FeedbackDemoRestoreSpec extends FunSuite:
  private val source = "def add(a, b):\n    return a + b\n"

  private def savedState(): js.Dynamic =
    js.Dynamic.literal(
      feedbackVersion = 2,
      exerciseId = "addition",
      language = "English",
      code = source,
      feedback = js.Dynamic.literal(
        exerciseId = "addition",
        language = "English",
        rawPython = source
      )
    )

  /** Whether the saved state is restorable after `change` was applied to it. */
  private def restorableAfter(change: js.Dynamic => Unit): Boolean =
    val state = savedState()
    change(state)
    FeedbackDemoElement.canRestoreFeedback(state)

  test("feedback is restorable when its saved context and source match") {
    assert(FeedbackDemoElement.canRestoreFeedback(savedState()))
  }

  test("source matching accepts CRLF and LF in either direction") {
    val state = savedState()
    state.code = source.replace("\n", "\r\n")
    assert(FeedbackDemoElement.canRestoreFeedback(state))
    state.code = source
    state.feedback.rawPython = source.replace("\n", "\r\n")
    assert(FeedbackDemoElement.canRestoreFeedback(state))
  }

  test("feedback is not restored when its version, task, source or any context field differs or is malformed") {
    val malformed = Seq[js.Any](js.undefined, null, 42, false)
    val versions = Seq[js.Any](1, js.undefined, null, "2").map { version =>
      s"version $version" -> { (state: js.Dynamic) => state.feedbackVersion = version }
    }
    val contexts = Seq(
      "another task" -> { (state: js.Dynamic) => state.feedback.exerciseId = "maximum" },
      "another source" -> { (state: js.Dynamic) => state.feedback.rawPython = source.replace("a + b", "a - b") },
      "collapsed whitespace in a literal" -> { (state: js.Dynamic) =>
        state.code = "def text():\n    return 'a  b'\n"
        state.feedback.rawPython = "def text():\n    return 'a b'\n"
      },
      "a trimmed line end" -> { (state: js.Dynamic) => state.feedback.rawPython = source.stripSuffix("\n") }
    )
    val sessionFields = for field <- Seq("exerciseId", "language", "code"); invalid <- malformed yield
      s"session $field $invalid" -> { (state: js.Dynamic) => state.updateDynamic(field)(invalid) }
    val feedbackFields = for field <- Seq("exerciseId", "language", "rawPython"); invalid <- malformed yield
      s"feedback $field $invalid" -> { (state: js.Dynamic) => state.feedback.updateDynamic(field)(invalid) }
    val feedbacks = (malformed :+ ("feedback": js.Any)).map { invalid =>
      s"feedback $invalid" -> { (state: js.Dynamic) => state.feedback = invalid }
    }
    val changes = versions ++ contexts ++ sessionFields ++ feedbackFields ++ feedbacks
    changes.foreach((name, change) => assert(!restorableAfter(change), name))
    assert(!FeedbackDemoElement.canRestoreFeedback(null.asInstanceOf[js.Dynamic]))
    assert(!FeedbackDemoElement.canRestoreFeedback(js.Dynamic.literal()))
  }
