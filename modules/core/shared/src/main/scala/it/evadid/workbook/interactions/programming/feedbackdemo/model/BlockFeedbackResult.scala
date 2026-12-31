package it.evadid.workbook.interactions.programming.feedbackdemo.model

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
