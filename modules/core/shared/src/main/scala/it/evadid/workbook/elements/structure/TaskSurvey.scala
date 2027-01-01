package it.evadid.workbook.elements.structure

import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookElement, WorkbookInteractionElement, WorkbookLabel}
import it.evadid.workbook.interactions.assignment.AssignmentInteraction
import it.evadid.workbook.interactions.basic.TextInteraction

/** The questions the study mode asks after a task ([[it.evadid.workbook.session.user.UserConfig.studyMode]]): the same
  * ones for every task. They are derived from the workbook ([[Workbook.taskSurveys]]) and no element of it, so they have
  * answers like any interaction but are no tasks: no progress, task point or jump counts them.
  */
final case class TaskSurvey(rating: AssignmentInteraction, problems: Seq[WorkbookElement]) {
  /** What the survey shows, in order. */
  val elements: Seq[WorkbookElement] = rating +: problems

  val interactions: Seq[WorkbookInteractionElement[? <: InteractionFormat]] = elements.flatMap(_.allInteractionsInThisInstance)
}

object TaskSurvey {
  /** The survey on the task box `task`; its answers are saved under `<task>-study-rating` and `<task>-study-problems`. */
  def on(task: ElementId): TaskSurvey = TaskSurvey(
    AssignmentInteraction.likert(ElementId(s"${task.text}-study-rating"), None,
      Seq(WorkbookLabel.StudyMode("Liked"), WorkbookLabel.StudyMode("Confident")),
      Seq(WorkbookLabel.StudyMode("StronglyDisagree"), WorkbookLabel.StudyMode("Disagree"), WorkbookLabel.StudyMode("Neutral"),
        WorkbookLabel.StudyMode("Agree"), WorkbookLabel.StudyMode("StronglyAgree"))),
    TextInteraction.question(WorkbookLabel.StudyMode("Problems"), ElementId(s"${task.text}-study-problems")))
}
