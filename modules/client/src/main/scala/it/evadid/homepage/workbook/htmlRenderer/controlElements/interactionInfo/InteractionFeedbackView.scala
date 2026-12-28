package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.workbook.abstractions.WorkbookLabel

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageMapContentId, LanguageSelection}
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.workbook.abstractions.{InteractionFormat, ScaffolderReference, WorkbookInteractionElement}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ProgramStructureGrader
import it.evadid.workbook.interactions.programming.{ProgrammingPermissionsGrader, ProgrammingTestGrader, ProtectedFunctionsGrader}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{ProgramDataTestGrader, ProgrammingUnitTestGrader}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{CommandUsageMeasure, RecreateShapeGrader, TurtleCommandUsageGrader, TurtleDrawingPolicy}
import it.evadid.homepage.control.info.interaction.GradingReporter
import it.evadid.workbook.interactions.assignment.AssignmentGrader
import it.evadid.workbook.interactions.programming.findLine.FindLineGrader
import it.evadid.workbook.interactions.blockchain.{HashCollisionGrader, HashPreimageGrader, Sha256PrefixGrader}
import it.evadid.workbook.interactions.pixel.PixelTargetGrader
import it.evadid.workbook.interactions.mailbox.{MailLinkCheckGrader, MailSortingGrader, MailboxGradingInfo}
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.reports.{GradingAction, GradingSummary, ScaffoldingReport}
import it.evadid.homepage.webElements.basic.LabelSelection
import FeedbackPresentation.*
import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try

/** Presentation model shared by an interaction's rows and side tabs; requests still belong to the interaction control. */
private[interactionInfo] final class InteractionFeedbackView[F <: InteractionFormat](
    val interaction: WorkbookInteractionElement[F],
    val reporter: GradingReporter,
    val fullInfo: FullInfo,
    helper: LaminarRenderHelper
) {
  private given ExecutionContext = ExecutionContext.global

  /** Whether the part checks anything ([[GradingReporter.graders]]) and offers hints. */
  val gradingSupported: Boolean = reporter.isGradingSupported
  val scaffoldingSupported: Boolean = reporter.isScaffoldingSupported

  val grading = reporter.summary
  /** The hints of every scaffolder ([[GradingReporter.scaffoldings]]). */
  val scaffoldings = reporter.scaffoldings
  /** The checks that led to the solution, as a solved exercise counts them; `None` before it is solved or untracked. */
  val solvedAtAttempt: Signal[Option[Int]] = reporter.report.map(report =>
    Option.when(report.checks.tracked && report.grading.status.passed)(report.checks.failedChecks + 1)).distinct
  val gradingAction: Signal[GradingAction] = reporter.report.map(_.gradingAction).distinct

  def label(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  /** The languages a text is shown in, first choice first. */
  def languageSelection: Signal[LanguageSelection] = fullInfo.signals.languageSelection

  def description(entry: GradingSummary.Entry): Signal[String] = entry.grader match {
    case grader: ProgramStructureGrader => fullInfo.signals.textSignal(grader.publicDescription)
    case grader: ProgramDataTestGrader =>
      fullInfo.signals.textSignal(grader.publicDescription, grader.descriptionValues)
    case grader: ProgrammingUnitTestGrader => grader.publicDescription
      .map(fullInfo.signals.textSignal).getOrElse(Val(grader.testId))
    case grader: RecreateShapeGrader => fullInfo.signals.textSignal(grader.publicDescription.getOrElse(
      if grader.comparisonPolicy == TurtleDrawingPolicy.AnyDrawing then InteractionEditorLabel.ProgrammingEditor("DrawingGraderDescription")
      else InteractionEditorLabel.ProgrammingEditor("ShapeGraderDescription")))
    case _: AssignmentGrader => fullInfo.signals.textSignal(InteractionEditorLabel.MatchingEditor("GraderDescription"))
    case _: FindLineGrader => fullInfo.signals.textSignal(InteractionEditorLabel.FindLineEditor("GraderDescription"))
    case grader: Sha256PrefixGrader => label(LanguageMapContentId("blockchainWorkbook/shaPrefixGrader")).map(_.filledIn(Seq(grader.zeros.toString)))
    case _: HashCollisionGrader => label(LanguageMapContentId("blockchainWorkbook/collisionGrader"))
    case grader: HashPreimageGrader => label(LanguageMapContentId("blockchainWorkbook/preimageGrader")).map(_.filledIn(Seq(grader.target)))
    case _: PixelTargetGrader => label(LanguageMapContentId("digitalWorkbooks/pixelTargetGrader"))
    case _: MailSortingGrader => fullInfo.signals.textSignal(InteractionEditorLabel.MailEditor("SortingGraderDescription"))
    case _: MailLinkCheckGrader => fullInfo.signals.textSignal(InteractionEditorLabel.MailEditor("LinkCheckGraderDescription"))
    case grader: TurtleCommandUsageGrader =>
      val measure = if grader.measure == CommandUsageMeasure.OccurrencesInCode then InteractionEditorLabel.ProgrammingEditor("UsageInCodeGraderDescription") else InteractionEditorLabel.ProgrammingEditor("UsageInExecutionGraderDescription")
      fullInfo.signals.textSignal(measure).map(template => template.filledIn(Seq(grader.command.universalInterpretation(), grader.maximum.toString)))
    case _: ProgrammingPermissionsGrader => label(ProgrammingPermissionsGrader.description)
    case _: ProtectedFunctionsGrader => label(ProtectedFunctionsGrader.description)
    case grader: ProgrammingTestGrader => Val(grader.testId)
    // Internal LLM instructions are not public descriptions; number criteria only when there are several.
    case grader if grader.gradingEntity == FeedbackEntity.LlmEntity =>
      if aiCriteria <= 1 then label(WorkbookLabel.FeedbackPanel("AiAssessment"))
      else label(WorkbookLabel.FeedbackPanel("AiCriterion")).map(_.filledIn(Seq(entry.index.toString)))
    case _ => label(WorkbookLabel.FeedbackPanel("TestNumber")).map(_.filledIn(Seq(entry.index.toString)))
  }

  private lazy val aiCriteria = reporter.graders.count(_.gradingEntity == FeedbackEntity.LlmEntity)

  /** Hidden tests reveal only their status; their description and feedback stay private. */
  def title(entry: GradingSummary.Entry): Signal[String] =
    if entry.hidden then label(WorkbookLabel.FeedbackPanel("HiddenTest")) else description(entry)

  def feedback(entry: GradingSummary.Entry): Option[Signal[String]] =
    if entry.hidden then None
    else (entry.grader, entry.result.flatMap(_.additionalData)) match {
      // The text names the number of correct connections; the matching renderer marks the wrong ones.
      case (grader: AssignmentGrader, Some(correct: Int)) => Some(fullInfo.signals.textSignal(InteractionEditorLabel.MatchingEditor("GraderCount"))
        .map(_.filledIn(Seq(correct.toString, grader.expected.size.toString))))
      case (_: MailSortingGrader, Some(MailboxGradingInfo(sorting, _))) =>
        Some(if sorting.completed then fullInfo.signals.textSignal(InteractionEditorLabel.MailEditor("SortingGraderCount"),
          Seq(sorting.correct.toString, sorting.total.toString))
        else fullInfo.signals.textSignal(InteractionEditorLabel.MailEditor("SortingGraderIncomplete"), Seq(sorting.sorted.toString, sorting.total.toString)))
      case (_: MailLinkCheckGrader, Some(MailboxGradingInfo(_, unchecked))) =>
        Some(fullInfo.signals.textSignal(
            if unchecked == 0 then InteractionEditorLabel.MailEditor("LinkCheckGraderPassed") else InteractionEditorLabel.MailEditor("LinkCheckGraderFailed"))
          .map(_.filledIn(Seq(unchecked.toString))))
      // The elements the graded program uses but may not, listed by their labels or as written in code.
      case (grader: ProgrammingPermissionsGrader, _) if entry.result.exists(_.verdict.contains(Verdict.Incorrect)) =>
        val found = entry.result.map(_.gradedState).collect { case state: ProgrammingState =>
          Try(grader.violations(state)).getOrElse(Nil)
        }.getOrElse(Nil)
        Some(InteractionFeedbackView.notPermitted(found, label))
      // The locked functions and dependencies the graded program changed and the given functions it lost, as written in code.
      case (grader: ProtectedFunctionsGrader, _) if entry.result.exists(_.verdict.contains(Verdict.Incorrect)) =>
        val state = entry.result.map(_.gradedState).collect { case state: ProgrammingState => state }

        def listed(found: ProgrammingState => Seq[String], text: LanguageMapContentId) =
          state.map(graded => Try(found(graded)).getOrElse(Nil)).filter(_.nonEmpty)
            .map(functions => label(text).map(_.filledIn(Seq(functions.mkString(", ")))))

        val parts = listed(grader.changed, ProtectedFunctionsGrader.failed).toSeq ++
          listed(grader.missing, ProtectedFunctionsGrader.missingFunctions).toSeq
        Some(if parts.isEmpty then label(ProtectedFunctionsGrader.failed).map(_.filledIn(Seq("")))
        else Signal.combineSeq(parts).map(_.mkString(" ")))
      case _ => entry.result.flatMap(_.feedbackInformation).map(fullInfo.signals.textSignal)
    }

  private def request(operation: => Future[?]): Unit = {
    val result = Try(operation).fold(Future.failed, identity)
    result.onComplete { outcome =>
      outcome.failed.foreach(error => fullInfo.loggerSystemInfo.uiAndDomLogger.logExceptionWarn("Could not request interaction feedback", error))
    }
  }

  /** Grades what the student sees: edits an editor shows but has not committed are committed first. */
  def requestGrading(): Unit = request(reporter.requestGrading())

  /** Asks `scaffolder` for a hint on the current answer; a failed one is asked again. */
  def requestScaffolding(scaffolder: ScaffolderReference): Unit =
    request(fullInfo.interactions.feedback(interaction).getOrCalculateScaffolding(scaffolder, retryErrors = true))
}

private[homepage] object InteractionFeedbackView {
  /** A permission check's feedback on a program using `found`: each by its label (resolved by `text`) or as written in
    * code, filled into [[ProgrammingPermissionsGrader.failed]].
    */
  def notPermitted(found: Seq[ProgrammingPermissionsGrader.Violation], text: LanguageMapContentId => Signal[String]): Signal[String] =
    Signal.combineSeq(found.map(_.label.fold(text, Val(_)))).map(_.mkString(", "))
      .combineWith(text(ProgrammingPermissionsGrader.failed)).map((elements, template) => template.filledIn(Seq(elements)))
}
