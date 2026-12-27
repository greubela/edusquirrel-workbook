package it.evadid.workbook.interactions.programming.feedbackdemo.config

import it.evadid.workbook.interactions.programming.feedbackdemo.model.BlockFeedbackPythonTest

/**
  * Configuration of the feedback pipeline for a specific exercise/submission.
  * Can be customized or overridden per exercise later on.
  */
final case class BlockFeedbackConfig(
    enableVmStaticChecks: Boolean = true,
    enablePythonStaticChecks: Boolean = true,
    enableUnitTests: Boolean = false,
    enableAiSummary: Boolean = false,
    visibleTests: Seq[BlockFeedbackPythonTest] = Nil,
    hiddenTests: Seq[BlockFeedbackPythonTest] = Nil,
    /** If false, hidden tests are never executed. */
    runHiddenTests: Boolean = true,

    /** If true, run hidden tests only if all visible tests pass. */
    runHiddenOnlyIfVisiblePass: Boolean = true,

    isScriptExercise: Boolean = false
)

object BlockFeedbackConfig {
  /** The configuration of a submission whose exercise the registry does not know. */
  val default: BlockFeedbackConfig = BlockFeedbackConfig(enableAiSummary = true)
}
