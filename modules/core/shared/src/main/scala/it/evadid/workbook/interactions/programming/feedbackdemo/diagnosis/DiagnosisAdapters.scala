package it.evadid.workbook.interactions.programming.feedbackdemo.diagnosis

import it.evadid.workbook.interactions.programming.feedbackdemo.decision.{BlockFeedbackSignals, DecisionLayer}
import it.evadid.workbook.interactions.programming.feedbackdemo.model.BlockFeedbackRequest
import it.evadid.workbook.interactions.programming.feedbackdemo.service.BlockFeedbackTestPlan

/** Per-exercise additions to a diagnosis: the pipeline works without them, and they add a tag where the exercise's ID
  * names a known kind of task.
  */
object DiagnosisAdapters:

  def applyAdapters(
      diagnosis: Diagnosis,
      request: BlockFeedbackRequest,
      plan: BlockFeedbackTestPlan,
      signals: BlockFeedbackSignals,
      decision: DecisionLayer.Decision
  ): Diagnosis =
    val id = request.exerciseId.toLowerCase
    val tag =
      if id.contains("balanced") || id.contains("bracket") then Some("stack")
      else if id.contains("two") && id.contains("sum") then Some("hashmap")
      else if id.contains("max") && id.contains("list") then Some("aggregation")
      else if id.contains("add") && id.contains("number") then Some("arithmetic")
      else None
    tag.fold(diagnosis)(found => diagnosis.copy(taskProfile = diagnosis.taskProfile.copy(tags = (diagnosis.taskProfile.tags :+ found).distinct)))
