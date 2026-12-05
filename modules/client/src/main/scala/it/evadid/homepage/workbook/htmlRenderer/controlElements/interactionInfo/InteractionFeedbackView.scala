package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import it.evadid.workbook.abstractions.WorkbookLabel

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ProgramStructureGrader
import it.evadid.workbook.interactions.programming.ProgrammingTestGrader
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{ProgramDataTestGrader, ProgrammingUnitTestGrader}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{CommandUsageMeasure, RecreateShapeGrader, TurtleCommandUsageGrader}
import it.evadid.homepage.control.info.interaction.GradingReporter
import it.evadid.workbook.interactions.matching.MatchingGrader
import it.evadid.workbook.interactions.emailSimulator.{MailLinkCheckGrader, MailSortingGrader, MailboxGradingInfo}
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.reports.{GradingSummary, ScaffoldingReport}
import it.evadid.homepage.webElements.basic.LabelSelection
import FeedbackPresentation.*
import scala.concurrent.{ExecutionContext, Future}

/** Presentation model shared by the overview panel and the editor sidebar; requests still belong to the interaction control. */
private[interactionInfo] final class InteractionFeedbackView[F <: InteractionFormat](
    val interaction: WorkbookInteractionElement[F],
    reporter: GradingReporter,
    fullInfo: FullInfo,
    helper: LaminarRenderHelper
) {
  private given ExecutionContext = ExecutionContext.global
  val disabled = reporter.disabled
  val grading = reporter.summary
  val scaffolding = reporter.scaffolding

  def label(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  def description(entry: GradingSummary.Entry): Signal[String] = entry.grader match {
    case grader: ProgramStructureGrader => fullInfo.signals.textSignal(grader.publicDescription)
    case grader: ProgramDataTestGrader =>
      fullInfo.signals.textSignal(grader.publicDescription).map(fill(_, grader.publicDescriptionArguments))
    case grader: ProgrammingUnitTestGrader => grader.publicDescription
      .map(fullInfo.signals.textSignal).getOrElse(Val(grader.testId))
    case _: RecreateShapeGrader => fullInfo.signals.textSignal(InteractionEditorLabel.ProgrammingEditor("ShapeGraderDescription"))
    case _: MatchingGrader => fullInfo.signals.textSignal(InteractionEditorLabel.MatchingEditor("GraderDescription"))
    case _: MailSortingGrader => fullInfo.signals.textSignal(InteractionEditorLabel.MailEditor("SortingGraderDescription"))
    case _: MailLinkCheckGrader => fullInfo.signals.textSignal(InteractionEditorLabel.MailEditor("LinkCheckGraderDescription"))
    case grader: TurtleCommandUsageGrader =>
      val measure = if grader.measure == CommandUsageMeasure.OccurrencesInCode then InteractionEditorLabel.ProgrammingEditor("UsageInCodeGraderDescription") else InteractionEditorLabel.ProgrammingEditor("UsageInExecutionGraderDescription")
      fullInfo.signals.textSignal(measure).map(template => template.replace("{command}", grader.command.universalInterpretation())
        .replace("{maximum}", grader.maximum.toString))
    case grader: ProgrammingTestGrader => Val(grader.testId)
    // Internal LLM instructions are not public descriptions; number criteria only when there are several.
    case grader if grader.gradingEntity == FeedbackEntity.LlmEntity =>
      if aiCriteria <= 1 then label(WorkbookLabel.FeedbackPanel("AiAssessment"))
      else label(WorkbookLabel.FeedbackPanel("AiCriterion")).map(_.replace("{number}", entry.index.toString))
    case _ => label(WorkbookLabel.FeedbackPanel("TestNumber")).map(_.replace("{number}", entry.index.toString))
  }

  private lazy val aiCriteria = interaction.gradingElements.count(_.gradingEntity == FeedbackEntity.LlmEntity)

  /** Hidden tests reveal only their status; their description and feedback stay private. */
  def title(entry: GradingSummary.Entry): Signal[String] =
    if entry.hidden then label(WorkbookLabel.FeedbackPanel("HiddenTest")) else description(entry)

  def feedback(entry: GradingSummary.Entry): Option[Signal[String]] =
    if entry.hidden then None
    else (entry.grader, entry.result.flatMap(_.additionalData)) match {
      // The text names the number of correct connections; the matching renderer marks the wrong ones.
      case (grader: MatchingGrader, Some(correct: Int)) => Some(fullInfo.signals.textSignal(InteractionEditorLabel.MatchingEditor("GraderCount"))
        .map(_.replace("{correct}", correct.toString).replace("{total}", grader.expected.size.toString)))
      case (_: MailSortingGrader, Some(MailboxGradingInfo(sorting, _))) =>
        Some(fullInfo.signals.textSignal(
          if sorting.completed then InteractionEditorLabel.MailEditor("SortingGraderCount") else InteractionEditorLabel.MailEditor("SortingGraderIncomplete"))
          .map(_.replace("{correct}", sorting.correct.toString).replace("{sorted}", sorting.sorted.toString)
            .replace("{total}", sorting.total.toString)))
      case (_: MailLinkCheckGrader, Some(MailboxGradingInfo(_, unchecked))) =>
        Some(fullInfo.signals.textSignal(
          if unchecked == 0 then InteractionEditorLabel.MailEditor("LinkCheckGraderPassed") else InteractionEditorLabel.MailEditor("LinkCheckGraderFailed"))
          .map(_.replace("{count}", unchecked.toString)))
      case _ => entry.result.flatMap(_.feedbackInformation).map(fullInfo.signals.textSignal)
    }

  def scaffoldingLabel(result: ScaffoldingReport): LanguageMapContentId = result.status.label

  /** The hint of the current scaffolding result in the page language; empty without one. */
  val hintText: Signal[String] = scaffolding.combineWith(fullInfo.signals.languageSelection).map((result, selection) =>
    result.feedback.fold("")(_.resolveText(selection)))

  /** The hint, or the status message while there is none. The hint is a function of the page language and the
    * status message one of four labels, so no signal is switched (see [[LabelSelection]]).
    */
  val scaffoldingText: Signal[String] =
    LabelSelection(scaffolding, ScaffoldingReport.Status.values.map(_.message), label)(result => Some(result.status.message))
      .combineWith(scaffolding, fullInfo.signals.languageSelection).map((status, result, selection) =>
        result.feedback.filter(_.availableLanguages.nonEmpty).fold(status)(_.resolveText(selection)))

  private def request(operation: => Future[?]): Unit = {
    val result = scala.util.Try(operation).fold(Future.failed, identity)
    result.onComplete { outcome =>
      outcome.failed.foreach(error => fullInfo.loggerSystemInfo.uiAndDomLogger.logExceptionWarn("Could not request interaction feedback", error))
    }
  }
  /** Grades what the student sees: edits an editor shows but has not committed are committed first. */
  def requestGrading(): Unit = request(fullInfo.interactions.requestGrading(interaction))
  def requestScaffolding(): Unit = request(fullInfo.interactions.feedback(interaction).getOrCalculateScaffolding(retryErrors = true))
}
