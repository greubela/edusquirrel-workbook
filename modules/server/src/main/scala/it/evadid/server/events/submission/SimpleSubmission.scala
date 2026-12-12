package it.evadid.server.events.submission

import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.util.logging.Logger
import it.evadid.workbook.abstractions.grading.GradingStatus
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.serialization.WorkbookElementReference
import it.evadid.workbook.reports.SubmittedInteraction
import it.evadid.workbook.session.SessionData
import upickle.default.*

import java.net.InetAddress
import java.time.Instant

/** The learner's latest answer of one interaction; `gradingStatus` is empty for interactions without graders. */
case class SubmittedInteractionState(interaction: WorkbookElementReference, format: InteractionFormat,
                                     lastStateSerialized: String, gradingStatus: Option[GradingStatus]) derives ReadWriter

/** The identity claimed in the submitted session (unverified) and the address it was received from. */
case class SubmittingUser(userName: String, userMail: String, userIp: InetAddress) derives ReadWriter

object SubmittingUser {
  /** Addresses are written as literals, without name lookups; reading accepts the same literals. */
  private given ReadWriter[InetAddress] = readwriter[String].bimap(_.getHostAddress, InetAddress.getByName)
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
    val interactions = SubmittedInteraction.all(session, workbook)
    val submitted = interactions.flatMap(interaction => interaction.history.map(latestAnswer(interaction, _)).fold(error => {
      logger.logExceptionWarn(s"Left the unreadable history of ${interaction.interaction.elementId} out of the submission summary", error)
      None
    }, identity))
    SimpleSubmission(session.timestampStorage, workbook.asRef,
      SubmittingUser(session.userInfo.name, session.userInfo.mail, userIp),
      interactions.size, interactions.count(_.interaction.gradingElements.nonEmpty), submitted)
  }

  /** The latest answer the learner gave, with the combined status of the interaction's authored graders for exactly
    * that answer.
    */
  private def latestAnswer[F <: InteractionFormat](submitted: SubmittedInteraction[F], history: InteractionHistory[F]): Option[SubmittedInteractionState] =
    submitted.latestGivenAnswer(history).map { answer =>
      SubmittedInteractionState(submitted.interaction.asRef, submitted.interaction.interactionFormat, submitted.serialized(answer),
        Option.when(submitted.interaction.gradingElements.nonEmpty)(submitted.recordedGrading(history, answer).status))
    }
}
