package it.evadid.workbook.review

import it.evadid.vm.state.GdpDeployedProgram

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.interactions.programming.GdpDeployedData
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.workbook.abstractions.{ElementId, ExecutionContextInformation, InteractionFormat}
import it.evadid.workbook.abstractions.grading.{GradedState, GradingEvidence, GradingResult, WorkbookInteractionGrader}
import it.evadid.workbook.history.InteractionHistory
import it.evadid.vm.state.{
  ConvertibleToProgrammingState, ProgrammingState,
  ProgrammingStateSnapStructured, ProgrammingStateTextBased, PseudoProgrammingState
}
import it.evadid.workbook.reports.{CheckReport, GradingSummary, InteractionReport, SubmittedInteraction}
import it.evadid.workbook.session.SessionData
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.sync.model.InteractionHistoryJson

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try
import it.evadid.core.datastructures.language.AppLanguage

/** A learner's submitted session file under review, read with [[SessionData.readFile]] against the current definition
  * of its workbook, which the session then holds. `fileName` identifies it among the reviewed files.
  */
final case class Submission(fileName: String, session: SessionData) {
  def submitted: Instant = session.timestampStorage

  /** Each interaction of the workbook with its submitted answer, by element id. */
  lazy val interactions: Map[ElementId, InteractionReview[?]] =
    SubmittedInteraction.all(session, session.workbookInfo.loadedWorkbook).map(submitted =>
      submitted.interaction.elementId -> InteractionReview(submitted)).toMap

  def interaction(id: ElementId): Option[InteractionReview[?]] = interactions.get(id)

  /** The answer of the interaction `id` if it is of `format`, whose state type the answer then has. */
  def answer[F <: InteractionFormat](format: F, id: ElementId): Option[InteractionFormat.State[F]] =
    interaction(id).filter(_.interaction.interactionFormat == format).map(_.answer.asInstanceOf[InteractionFormat.State[F]])

  /** Whether the learner worked in the version deployed for the GdP course before the update: an answer of an
    * interaction is held unconverted as that version wrote it ([[GdpDeployedProgram.isDeployed]]).
    */
  lazy val writtenBeforeUpdate: Boolean =
    interactions.values.exists(_.history.toOption.exists(_.answerEvents.exists(event => GdpDeployedProgram.isDeployed(event.newState))))
}

/** The submitted answer of one interaction as its history reports it ([[SubmittedInteraction.report]]): the latest
  * answer the learner gave, how its recorded gradings judged it and how many checks failed before it passed
  * ([[CheckReport]]). An unreadable history reviews as the interaction's default answer; [[history]] keeps the failure,
  * and the criteria showing it are the reviewer's.
  */
final case class InteractionReview[F <: InteractionFormat](submitted: SubmittedInteraction[F]) {
  def interaction = submitted.interaction

  def history: Try[InteractionHistory[F]] = submitted.history

  private def report: InteractionReport[F] = submitted.report

  private lazy val readable: InteractionHistory[F] = history.getOrElse(InteractionHistory.empty(interaction.interactionFormat))

  def answer: InteractionFormat.State[F] = report.answer

  def answered: Boolean = report.interacted

  def recordedGrading: GradingSummary = report.grading

  /** Answered and judged correct by every authored grader, as the page reports it. */
  def finished: Boolean = report.finished

  def failedChecks: Int = report.checks.failedChecks

  /** The answer as reviewers read it; where the history could not be read, the latest answer it saved, shown as saved
    * ([[AnswerText.saved]]) without reading it in its format, else the default answer.
    */
  lazy val answerText: AnswerText = savedUnreadable.getOrElse(AnswerText.of(answer, submitted.serialized(answer)))
  private lazy val savedUnreadable: Option[AnswerText] = history.failed.toOption.flatMap(_ => submitted.stored.flatMap(AnswerText.saved))

  /** Whether reviewers have an answer to read: one given, or one saved in a history that could not be read. */
  def shown: Boolean = answered || savedUnreadable.nonEmpty

  /** Whether `regrade` grades this answer again: one of its format, from a history that could be read. */
  def regradable(regrade: ReviewRegrade[?]): Boolean = history.isSuccess && regrade.format == interaction.interactionFormat

  /** The answer graded again as `regrade` says, if [[regradable]], each grader as the check button runs it
    * ([[WorkbookInteractionGrader.gradeStateSafe]]) with the answers its history recorded; recorded results are not
    * consulted.
    */
  def regrade(regrade: ReviewRegrade[?], context: ExecutionContextInformation): Future[GradingSummary] = {
    given ExecutionContext = context.futureExecutionContext

    val graders = regraders(regrade)
    val importance = report.latestGiven.fold(UpdateImportance.DEFAULT)(_.updateImportance)
    val answers = GradingEvidence.of(readable)
    Future.sequence(graders.map(_.gradeStateSafe(answer, forceGrading = true, importance, context, answers))).map(results =>
      GradingSummary(graders, GradedState(answer, results.map(result => result.grader -> result).toMap)))
  }

  /** The results of `summary`, this answer graded again, as a history of their gradings: how a saved review keeps them
    * ([[ReviewArchive]]).
    */
  def regradedHistory(summary: GradingSummary): InteractionHistoryJson = {
    val format = interaction.interactionFormat
    // The summary graded this interaction's answer, so its results are of this interaction's format.
    val results = summary.entries.flatMap(_.result).map(_.asInstanceOf[GradingResult[InteractionFormat.State[F], InteractionFormat.Grading[F]]])
    InteractionHistoryJson.fromHistory(format, InteractionHistory.empty(format).addGradings(results))
  }

  /** This answer graded again as `regrade` says, read from the history [[regradedHistory]] saved: the results it
    * recorded for this answer, as recorded gradings are read ([[InteractionHistory.gradingForState]]).
    */
  def regraded(regrade: ReviewRegrade[?], saved: InteractionHistoryJson): GradingSummary = {
    val graders = regraders(regrade)
    GradingSummary(graders, saved.typedAs(interaction.interactionFormat).gradingForState(graders, answer))
  }

  private def regraders(regrade: ReviewRegrade[?]): Seq[WorkbookInteractionGrader[InteractionFormat.State[F], InteractionFormat.Grading[F]]] = {
    require(regradable(regrade), s"${interaction.elementId} is not graded again")
    // Of this interaction's format (regradable), so its checks grade this interaction's answers.
    val same = regrade.asInstanceOf[ReviewRegrade[F]]
    interaction.gradingElements.filter(same.select) ++ same.checks
  }
}

/** An answer as reviewers read it: a program's source (`language`), else its saved JSON, indented. */
final case class AnswerText(text: String, language: Option[ProgrammingLanguage])

object AnswerText {
  def of(answer: Any, serialized: => String): AnswerText = answer match {
    case program: ProgrammingState => programText(program)
    case text: String => AnswerText(text, None)
    case _ => AnswerText(Try(JsonText.render(JsonText.parse(serialized), indent = 2)).getOrElse(serialized), None)
  }

  /** The latest answer `stored` saved ([[InteractionHistory.latestWrittenAnswer]]), as saved: a program's source
    * modules, else the answer's JSON, indented. For histories that could not be read, so that reviewers still see what
    * was answered.
    */
  def saved(stored: InteractionHistoryJson): Option[AnswerText] =
    InteractionHistory.latestWrittenAnswer(stored.historyJson).map { state =>
      Try(state("value")("modules").arr.map(_("text").str).toSeq).toOption.filter(_.nonEmpty)
        .fold(AnswerText(JsonText.render(state, indent = 2), None))(sources => AnswerText(sources.mkString("\n\n"), None))
    }

  /** Java and Python as written, a deployed answer as that version held it, Snap and trees as their Java conversion. */
  private def programText(program: ProgrammingState): AnswerText = program match {
    case text: ProgrammingStateTextBased => AnswerText(text.toString, Some(text.associatedLanguage))
    case PseudoProgrammingState(legacy: ConvertibleToProgrammingState.LegacyProgrammingState, _) => legacy.source match {
      case ConvertibleToProgrammingState.LegacySource.Text(text, language) => AnswerText(text, Some(language))
      case ConvertibleToProgrammingState.LegacySource.Tree(_) => converted(program)
    }
    case snap: ProgrammingStateSnapStructured => Try(converted(snap)).getOrElse(AnswerText(snap.projectXml, Some(snap.associatedLanguage)))
    case other => converted(other)
  }

  private def converted(program: ProgrammingState): AnswerText =
    Try(AnswerText(program.toJavaCode, Some(AppLanguage.Java)))
      .getOrElse(AnswerText(program.toString, None))
}
