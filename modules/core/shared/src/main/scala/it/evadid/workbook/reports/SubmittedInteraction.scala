package it.evadid.workbook.reports

import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.session.SessionData
import it.evadid.workbook.sync.model.InteractionHistoryJson

import scala.util.Try

/** One interaction of a submitted session with the history the session holds for it, read in its format. Readers of
  * submissions (the server's submission summary, the review of submitted session files) start here.
  */
final case class SubmittedInteraction[F <: InteractionFormat](interaction: WorkbookInteractionElement[F],
    stored: Option[InteractionHistoryJson]) {
  /** The stored history; empty where the session holds none, a failure where it cannot be read or reading left out an
    * answer: reviewers then see the latest answer saved ([[it.evadid.workbook.review.AnswerText.saved]]) instead of an
    * earlier one. Other unreadable events (feedback, annotations) are only left out.
    */
  lazy val history: Try[InteractionHistory[F]] =
    stored.fold(Try(InteractionHistory.empty(interaction.interactionFormat))) { record =>
      Try(record.typedAs(interaction.interactionFormat))
        .flatMap(_.toRight(IllegalArgumentException(s"The history has the format ${record.format.persistedName}")).toTry)
        .map { history =>
          val written = record.historyJson("events")("values").arr.count(_.objOpt.exists(_.contains("newState")))
          require(written == history.answerEvents.size, s"${written - history.answerEvents.size} saved answers cannot be read")
          history
        }
    }

  /** What the stored history reports: the latest answer the learner gave and how it was judged. */
  lazy val report: InteractionReport[F] = InteractionReport.of(interaction, history)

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
      case (context, history) if context.scenarioId.contains(workbook.workbookId) => context.keyForSerialisation -> history
    }
    workbook.allInteractionsInThisInstance.distinctBy(_.elementId).map(interaction => of(interaction, histories.get(interaction.keyForSerialization)))
  }

  private def of[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], stored: Option[InteractionHistoryJson]): SubmittedInteraction[F] =
    SubmittedInteraction(interaction, stored)
}
