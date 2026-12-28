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
import it.evadid.workbook.reports.{GradingAction, GradingSummary, GradingTexts, ScaffoldingReport}
import it.evadid.homepage.webElements.basic.LabelSelection
import FeedbackPresentation.*
import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try

/** Presentation model shared by an interaction's rows and the editor sidebar; requests still belong to the interaction control. */
private[interactionInfo] final class InteractionFeedbackView[F <: InteractionFormat](
    val interaction: WorkbookInteractionElement[F],
    reporter: GradingReporter,
    fullInfo: FullInfo,
    helper: LaminarRenderHelper
) {
  private given ExecutionContext = ExecutionContext.global

  /** Whether the part checks anything ([[GradingReporter.graders]]) and offers hints. */
  val gradingSupported: Boolean = reporter.isGradingSupported
  val scaffoldingSupported: Boolean = reporter.isScaffoldingSupported

  val grading = reporter.summary
  val scaffolding = reporter.scaffolding
  /** The hints of every scaffolder ([[GradingReporter.scaffoldings]]). */
  val scaffoldings = reporter.scaffoldings
  /** The checks that led to the solution, as a solved exercise counts them; `None` before it is solved or untracked. */
  val solvedAtAttempt: Signal[Option[Int]] = reporter.report.map(report =>
    Option.when(report.checks.tracked && report.grading.status.passed)(report.checks.failedChecks + 1)).distinct
  val gradingAction: Signal[GradingAction] = reporter.report.map(_.gradingAction).distinct

  def label(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  /** The languages a text is shown in, first choice first. */
  def languageSelection: Signal[LanguageSelection] = fullInfo.signals.languageSelection

  /** The entry's title and feedback as core names them ([[GradingTexts]]), in the current language. */
  def title(entry: GradingSummary.Entry): Signal[String] =
    grading.map(summary => GradingTexts.title(summary, entry)).flatMapSwitch(fullInfo.signals.messageSignal)

  def feedback(entry: GradingSummary.Entry): Option[Signal[String]] =
    GradingTexts.feedback(entry).map(text => fullInfo.signals.texts.map(text.in).distinct)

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

  /** Whether another hint can be asked for: not once a stepwise scaffolder gave all its hints. */
  val moreHints: Signal[Boolean] = scaffolding.map(_.more).distinct

  /** The hints a stepwise scaffolder gave the task, oldest first, each in the page language; empty for other scaffolders. */
  val shownSteps: Signal[Seq[LanguageMapContent]] = scaffolding.map(report => report.kind match {
    case ScaffoldingReport.Kind.Steps(_) => report.hints.map(_.text)
    case _ => Nil
  }).distinct
    .combineWith(fullInfo.signals.languageSelection).map((shown, selection) => shown.flatMap(_.resolve(selection)))

  private def request(operation: => Future[?]): Unit = {
    val result = Try(operation).fold(Future.failed, identity)
    result.onComplete { outcome =>
      outcome.failed.foreach(error => fullInfo.loggerSystemInfo.uiAndDomLogger.logExceptionWarn("Could not request interaction feedback", error))
    }
  }

  /** Grades what the student sees: edits an editor shows but has not committed are committed first. */
  def requestGrading(): Unit = request(reporter.requestGrading())

  /** Asks the side panel's scaffolder for a hint ([[GradingReporter.scaffolder]]). */
  def requestScaffolding(): Unit = reporter.scaffolder.foreach(requestScaffolding)

  /** Asks `scaffolder` for a hint on the current answer; a failed one is asked again. */
  def requestScaffolding(scaffolder: ScaffolderReference): Unit =
    request(fullInfo.interactions.feedback(interaction).getOrCalculateScaffolding(scaffolder, retryErrors = true))
}

