package it.evadid.workbook.interactions.programming.feedbackdemo.model

import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap, LanguageSelection}
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.workbook.interactions.programming.feedbackdemo.config.BlockFeedbackConfig
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.ProgrammingStateConverter

/**
  * Metadata for a feedback invocation (exercise ID, user ID, etc.).
  * Optional useful later for logging/analytics.
  */
final case class BlockFeedbackMeta(
    exerciseId: Option[String] = None,
    userId: Option[String] = None
)

/**
  * Neutral request type for the feedback pipeline.
  * Decouples the public API from the internal orchestration.
  */
final case class BlockFeedbackRequest(
    exerciseText: LanguageMap[HumanLanguage],
    studentCodePython: BeExpression,
    pythonSourceOverride: Option[String] = None,
    submissionNr: Int,
    config: BlockFeedbackConfig,
    meta: BlockFeedbackMeta = BlockFeedbackMeta(),
    humanLanguage: HumanLanguage = LanguageSelection.defaultHuman
) {

  /** Derives Python source from the VM expression tree. */
  def pythonSource: String =
    pythonSourceOverride
      .map(_.replace("\r\n", "\n"))
      .getOrElse(ProgrammingStateConverter.fragment(studentCodePython, AppLanguage.Python, humanLanguage, withoutUnparsable = true))
}
