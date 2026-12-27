package it.evadid.workbook.interactions.programming.feedbackdemo.model

/** A Python unit test of a demo exercise: assert statements only, run as a core
  * [[it.evadid.vm.execution.unittest.ProgramTest]].
  */
final case class BlockFeedbackPythonTest(
    name: String,
    code: String,
    hint: Option[String] = None,
    hintDE: Option[String] = None
)
