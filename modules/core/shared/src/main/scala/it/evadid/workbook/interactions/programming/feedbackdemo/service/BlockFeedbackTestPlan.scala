package it.evadid.workbook.interactions.programming.feedbackdemo.service

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.workbook.interactions.programming.feedbackdemo.model.{BlockFeedbackPythonTest, BlockFeedbackRequest}

/** The tests of a submission and the hints derived from its source. */
final case class BlockFeedbackTestPlan(
    visibleTests: Seq[BlockFeedbackPythonTest],
    hiddenTests: Seq[BlockFeedbackPythonTest],
    derivedHints: Seq[String]
)

/** Derives the test plan of a submission: the exercise's tests and the hints its source alone calls for. */
object BlockFeedbackTestFactory:

  def deriveTestPlan(request: BlockFeedbackRequest): BlockFeedbackTestPlan =
    val hints = deriveHintsFromSubmission(request)

    BlockFeedbackTestPlan(
      visibleTests = request.visibleTests,
      hiddenTests = request.hiddenTests,
      derivedHints = hints
    )

  private def deriveHintsFromSubmission(
      request: BlockFeedbackRequest
  ): Seq[String] =
    val code = request.pythonSource.trim
    val builder = Seq.newBuilder[String]
    if code.isEmpty then
      if request.humanLanguage == AppLanguage.German then
        builder += "Noch kein Code vorhanden. Bitte starte mit einer Lösungsskizze."
      else
        builder += "No code yet. Please start with a solution sketch."
    if code.contains("TODO") then
      builder += "TODO-Marker sind noch vorhanden. Überarbeite den Code vor dem Einreichen."
    builder.result()
