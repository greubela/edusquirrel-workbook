package it.evadid.workbook.reports

import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.session.SessionData
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.sync.model.InteractionHistoryJson

import scala.util.Try

/** One interaction of a submitted session with the history the session holds for it, read in its format. Readers of
  * submissions (the server's submission summary, the review of submitted session files) start here.
  */
final case class SubmittedInteraction[F <: InteractionFormat](interaction: WorkbookInteractionElement[F],
                                                              stored: Option[InteractionHistoryJson]) {
  /** The stored history; empty where the session holds none, a failure where it cannot be read. */
  lazy val history: Try[InteractionHistory[F]] =
    Try(stored.fold(InteractionHistory.empty(interaction.interactionFormat))(_.typedAs(interaction.interactionFormat)))

  /** The latest answer the learner gave: DEFAULT answers are not given. */
  def latestGivenAnswer(history: InteractionHistory[F]): Option[InteractionFormat.State[F]] =
    history.answerStates.filter(_.updateImportance != UpdateImportance.DEFAULT).maxByOption(_.timestamp).map(_.value)

  /** The recorded results of the interaction's authored graders for `answer`. */
  def recordedGrading(history: InteractionHistory[F], answer: InteractionFormat.State[F]): GradingSummary =
    GradingSummary(interaction.gradingElements, history.gradingForState(interaction.gradingElements, answer))

  /** `answer` as its format saves it. */
  def serialized(answer: InteractionFormat.State[F]): String =
    InteractionFormat.codecsFor(interaction.interactionFormat).stateSerializer.serialize(answer)
}

object SubmittedInteraction {
  /** The interactions of `workbook`, in workbook order, each with the history `session` holds for it in that
    * workbook's scenario.
    */
  def all(session: SessionData, workbook: Workbook): Seq[SubmittedInteraction[?]] = {
    val histories = session.knownUsageData.collect {
      case (context, history) if context.scenarioId == workbook.workbookId => context.keyForSerialisation -> history
    }
    workbook.allInteractionsInThisInstance.distinctBy(_.elementId).map(interaction => of(interaction, histories.get(interaction.keyForSerialization)))
  }

  private def of[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], stored: Option[InteractionHistoryJson]): SubmittedInteraction[F] =
    SubmittedInteraction(interaction, stored)
}
