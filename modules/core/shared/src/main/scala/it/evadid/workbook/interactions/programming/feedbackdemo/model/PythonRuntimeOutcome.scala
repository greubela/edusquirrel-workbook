package it.evadid.workbook.interactions.programming.feedbackdemo.model

/** The answer's test results as the tutor reads them from the recorded gradings: each test, how the tests ended as a
  * whole, the share of passed tests, the first error the program stopped with, and what it wrote, where known.
  */
final case class PythonRuntimeOutcome(
    tests: Seq[PythonTestResult],
    runStatus: Option[PythonRunStatus],
    normalizedScore: Option[Double],
    runtimeError: Option[String],
    stdout: Option[String],
    stderr: Option[String]
)

object PythonRuntimeOutcome:
  val empty: PythonRuntimeOutcome = PythonRuntimeOutcome(Seq.empty, None, None, None, None, None)

/** How the tests of a submission ended as a whole. */
enum PythonRunStatus {
  case Success, Failed, RuntimeError
}
