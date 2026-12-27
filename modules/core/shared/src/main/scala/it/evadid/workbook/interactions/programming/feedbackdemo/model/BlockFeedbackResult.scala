package it.evadid.workbook.interactions.programming.feedbackdemo.model

/** How a test of the answer ended, as the tutor reads it from the test's grading: its expectation and what the run
  * gave instead, both as text, and its hint.
  */
final case class PythonTestResult(
    name: String,
    passed: Boolean,
    expected: String,
    actual: String,
    message: Option[String]
)

/** The feedback the tutor composed: a summary of the tests, its hints, and those it shows (the summary where it has
  * none).
  */
final case class BlockFeedbackResult(
    summary: String,
    tests: Seq[PythonTestResult],
    generalHints: Seq[String],
    displayHints: Seq[String] = Seq.empty,
    allTestsPassed: Boolean = false
)
