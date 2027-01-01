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
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{CommandUsageMeasure, RecreateShapeGrader, TurtleCommandUsageGrader}
import it.evadid.homepage.control.info.interaction.GradingReporter
import it.evadid.workbook.interactions.assignment.AssignmentGrader
import it.evadid.workbook.interactions.programming.findLine.FindLineGrader
import it.evadid.workbook.interactions.blockchain.{HashCollisionGrader, HashPreimageGrader, Sha256PrefixGrader}
import it.evadid.workbook.interactions.pixel.PixelTargetGrader
import it.evadid.workbook.interactions.mailbox.{MailLinkCheckGrader, MailSortingGrader, MailboxGradingInfo}
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.reports.{GradedPart, GradingAction, GradingSummary, GradingText, GradingTexts, ScaffoldingReport, CheckReport}
import it.evadid.homepage.webElements.basic.LabelSelection
import FeedbackPresentation.*
import scala.concurrent.{ExecutionContext, Future}
import it.evadid.core.datastructures.language.LanguageTexts
import it.evadid.workbook.abstractions.feedback.FeedbackRecord
import it.evadid.workbook.abstractions.scaffolding.HintRequest
import it.evadid.workbook.interactions.gpt.chat.TaskChat
import java.time.Instant
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.{WorkbookContentPreview, WorkbookContentView}
import it.evadid.workbook.control.InteractionSignals.historySignal
import scala.util.Try

/** Presentation model shared by an interaction's rows and side tabs; requests still belong to the interaction control. */
private[interactionInfo] final class InteractionFeedbackView[F <: InteractionFormat](
    val part: GradedPart[F],
    val reporter: GradingReporter,
    val fullInfo: FullInfo,
    helper: LaminarRenderHelper
) {
  private given ExecutionContext = ExecutionContext.global

  val interaction: WorkbookInteractionElement[F] = part.interaction

  /** Whether the part checks anything ([[GradingReporter.graders]]) and offers hints. */
  val gradingSupported: Boolean = reporter.isGradingSupported
  val scaffoldingSupported: Boolean = reporter.isScaffoldingSupported

  val grading = reporter.summary
  /** The hints of every scaffolder ([[GradingReporter.scaffoldings]]). */
  val scaffoldings = reporter.scaffoldings
  /** The checks until the exercise was solved ([[CheckReport.attempts]]); 0 before the first one or where untracked. */
  val attempts: Signal[Int] = reporter.report.map(_.checks.attempts).distinct
  val gradingAction: Signal[GradingAction] = reporter.report.map(_.gradingAction).distinct

  def label(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  /** The languages a text is shown in, first choice first. */
  def languageSelection: Signal[LanguageSelection] = fullInfo.signals.languageSelection

  /** The entry's title and feedback as core names them ([[GradingTexts]]), in the current language. */
  def title(entry: GradingSummary.Entry): Signal[String] = TestOverview.testTitle(fullInfo, grading, entry)

  /** Feedback a grader wrote shows as the workbook shows content (Markdown, code), feedback core names as words. */
  def feedback(entry: GradingSummary.Entry): Option[Element] = GradingTexts.feedback(entry).map {
    case GradingText.Written(content) => div(cls := "feedback-text feedback-content", show(content))
    case named => FeedbackEntryRow.words(fullInfo.signals.texts.map(named.in).distinct)
  }

  private def request(operation: => Future[?]): Unit = {
    val result = Try(operation).fold(Future.failed, identity)
    result.onComplete { outcome =>
      outcome.failed.foreach(error => fullInfo.loggerSystemInfo.uiAndDomLogger.logExceptionWarn("Could not request interaction feedback", error))
    }
  }

  /** Grades what the student sees: edits an editor shows but has not committed are committed first. */
  def requestGrading(): Unit = request(reporter.requestGrading())

  /** The task's chat as it stands ([[TaskChat.of]]): derived again whenever the history or the page language changes. */
  lazy val chat: Signal[TaskChat] = fullInfo.interactions.historySignal(interaction).combineWith(fullInfo.signals.texts.map(_.human).distinct)
    .map((history, language) => TaskChat.of(part, history, history.latestAnswer.map(_.value).getOrElse(interaction.defaultValue),
      language, Instant.now()))

  /** `content` as the workbook shows content ([[WorkbookContentView]]). */
  def show(content: WorkbookContent): Element = WorkbookContentView(fullInfo, content)

  /** `content` as a compact preview that can be enlarged, as items show content ([[WorkbookContentPreview]]). */
  def preview(content: WorkbookContent): Element = {
    val shown = WorkbookContentPreview(fullInfo, content)
    shown.withEnlarge(shown.content)
  }

  /** The page's texts, for content of the chat. */
  def texts: Signal[LanguageTexts] = fullInfo.signals.texts

  /** Whether `scaffolder` chats: it answers questions, so that asking it opens the task's chat ([[TaskChatDialog]]). */
  def chats(scaffolder: ScaffolderReference): Boolean =
    part.scaffolders.exists(element => element.reference == scaffolder && element.answersQuestions)

  /** Asks `scaffolder` what `question` asks with the current answer; a failed hint is asked again. */
  def ask(scaffolder: ScaffolderReference, question: HintRequest): Future[FeedbackRecord[?]] =
    Try(fullInfo.interactions.feedback(interaction).getOrCalculateScaffolding(scaffolder, retryErrors = true, question, part)).fold(Future.failed, identity)

  /** Asks `scaffolder` for a hint on the current answer; a failed one is asked again. */
  def requestScaffolding(scaffolder: ScaffolderReference): Unit =
    request(fullInfo.interactions.feedback(interaction).getOrCalculateScaffolding(scaffolder, retryErrors = true, part = part))
}

