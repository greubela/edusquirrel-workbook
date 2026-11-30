package it.evadid.server.events.submission

import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.util.logging.Logger
import it.evadid.workbook.abstractions.grading.GradingStatus
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.workbook.serialization.WorkbookElementReference
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.reports.GradingSummary
import it.evadid.workbook.session.SessionData
import upickle.default.*

import java.net.InetAddress
import java.time.Instant
import scala.util.Try

/** The learner's latest answer of one interaction; `gradingStatus` is empty for interactions without graders. */
case class SubmittedInteractionState(interaction: WorkbookElementReference, format: InteractionFormat,
                                     lastStateSerialized: String, gradingStatus: Option[GradingStatus]) derives ReadWriter

/** The identity claimed in the submitted session (unverified) and the address it was received from. */
case class SubmittingUser(userName: String, userMail: String, userIp: InetAddress)

object SubmittingUser {
  /** Addresses are written as literals, without name lookups; reading accepts the same literals. */
  private given ReadWriter[InetAddress] = readwriter[String].bimap(_.getHostAddress, InetAddress.getByName)
  given ReadWriter[SubmittingUser] = macroRW
}

/** Abbreviated submission sent to the learner: one entry per answered interaction, in workbook order.
  * `interactionCount` counts the workbook's interactions, `gradedInteractionCount` those with authored graders.
  */
case class SimpleSubmission(submittedAt: Instant, workbook: WorkbookElementReference, submittingUser: SubmittingUser,
                            interactionCount: Int, gradedInteractionCount: Int,
                            submittedInteractions: Seq[SubmittedInteractionState]) derives ReadWriter {
  def missingCount: Int = interactionCount - submittedInteractions.size
  def correctCount: Int = submittedInteractions.count(_.gradingStatus.contains(GradingStatus.Correct))
}

object SimpleSubmission {

  /** Only histories of the session's own workbook count; an unreadable or mismatched history is logged and left out. */
  def from(session: SessionData, userIp: InetAddress, logger: Logger): SimpleSubmission = {
    val workbook = session.workbookInfo.loadedWorkbook
    val histories = session.knownUsageData.collect {
      case (context, history) if context.scenarioId == workbook.workbookId => context.keyForSerialisation -> history
    }
    val interactions = workbook.allInteractionsInThisInstance.distinctBy(_.elementId)
    val submitted = interactions.flatMap { interaction =>
      histories.get(interaction.keyForSerialization).flatMap(stored =>
        Try(latestAnswer(interaction, stored)).fold(error => {
          logger.logExceptionWarn(s"Left the unreadable history of ${interaction.elementId} out of the submission summary", error)
          None
        }, identity))
    }
    SimpleSubmission(session.timestampStorage, workbook.asRef,
      SubmittingUser(session.userInfo.name, session.userInfo.mail, userIp),
      interactions.size, interactions.count(_.gradingElements.nonEmpty), submitted)
  }

  /** The latest answer the learner gave (DEFAULT answers are not given), with the combined status of the interaction's
    * authored graders for exactly that answer.
    */
  private def latestAnswer[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], stored: InteractionHistoryJson): Option[SubmittedInteractionState] = {
    val history = stored.typedAs(interaction.interactionFormat)
    val graders = interaction.gradingElements
    history.answerStates.filter(_.updateImportance != UpdateImportance.DEFAULT).maxByOption(_.timestamp).map { latest =>
      SubmittedInteractionState(interaction.asRef, interaction.interactionFormat,
        InteractionFormat.codecsFor(interaction.interactionFormat).stateSerializer.serialize(latest.value),
        Option.when(graders.nonEmpty)(GradingSummary(graders, history.gradingForState(graders, latest.value)).status))
    }
  }
}
