package it.evadid.server.events.submission

import it.evadid.workbook.sync.Application
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.session.user.UserId
import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.session.user.{User, UserConfig}
import it.evadid.workbook.sync.destination.DatabaseConfigWithCredentials
import it.evadid.workbook.sync.destination.DatabaseHistoryFormat
import it.evadid.workbook.abstractions.InteractionFormat.{ChoiceInteractionFormat, TextInteractionFormat}
import it.evadid.workbook.abstractions.grading.{Assessment, GradingResult, Verdict}
import it.evadid.workbook.abstractions.{ElementId, FeedbackRunningBehavior}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction.*
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.sync.destination.SyncDestinationDefinition.SyncDestinationBasedOnHistoryDatabase
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.workbook.sync.{SyncContext, SyncInformation, UpdateImportance, UsageContext}
import it.evadid.workbook.history.{InteractionHistory, InteractionState}
import it.evadid.workbook.session.{AllWorkbookInfo, SessionData, WorkbookConfig}
import java.time.{Duration, LocalDateTime, ZoneOffset}

/** A submitted session with a revised text answer, a graded choice, an unanswered task holding only its DEFAULT answer, a foreign-workbook history and
  * destination credentials that must never leave the backend. */
object SubmissionFixtures {
  private def id(key: String) = LanguageMapContentId(s"submission/$key")

  private val savedAt = LocalDateTime.of(2026, 11, 27, 10, 15, 30).toInstant(ZoneOffset.UTC)

  val essay: TextInteraction = TextInteraction(ElementId("essay"))
  val quiz: WorkbookContentChoiceInteraction = WorkbookContentChoiceInteraction(ElementId("quiz"),
    ChoiceConfig(id("prompt"), Some(false), FeedbackRunningBehavior.RUN_ALWAYS),
    Seq(ChoiceOptionWorkbookContent(WorkbookContent(id("right")), Some(GradingForChoice(Verdict.Correct, id("yes")))),
      ChoiceOptionWorkbookContent(WorkbookContent(id("wrong")), Some(GradingForChoice(Verdict.Incorrect, id("no"))))))
  val untouched: TextInteraction = TextInteraction(ElementId("untouched"))

  val workbook: Workbook = Workbook(WorkbookId("courses/submission-test"),
    WorkbookMetadata(Set(User("Author", UserId("author"), "author@example.invalid")), Set.empty, id("title"), LanguageConfig(List(English))),
    Seq(WorkbookSection(ElementId("main"), WorkbookSectionMetadata(id("section")), Seq(essay, quiz, untouched))))

  val student: User = User("Änne Student", UserId("student-1"), "student@example.org")

  val quizAnswer: ChoiceState = quiz.select(quiz.defaultValue, 0, selected = true, savedAt.minus(Duration.ofMinutes(5)))

  private def context(scenario: String, key: String): SyncContext = UsageContext(Application.Edusquirrel, Some(WorkbookId(scenario)), student.id).toSyncContext(key)

  private val essayHistory = InteractionHistoryJson.fromHistory(TextInteractionFormat, InteractionHistory.empty(TextInteractionFormat)
    .addState(InteractionState("first draft", UpdateImportance.MAJOR, savedAt.minus(Duration.ofMinutes(20))))
    .addState(InteractionState("final answer", UpdateImportance.MAJOR, savedAt.minus(Duration.ofMinutes(10)))))

  private val quizHistory = InteractionHistoryJson.fromHistory(ChoiceInteractionFormat, InteractionHistory.empty(ChoiceInteractionFormat)
    .addState(InteractionState(quizAnswer, UpdateImportance.MAJOR, savedAt.minus(Duration.ofMinutes(5))))
    .addGrading(GradingResult.completed(quiz.gradingElements.head, quizAnswer, Assessment(Verdict.Correct), savedAt.minus(Duration.ofMinutes(4)))))

  private val untouchedHistory = InteractionHistoryJson.fromHistory(TextInteractionFormat, InteractionHistory.empty(TextInteractionFormat)
    .addState(InteractionState(untouched.defaultValue, UpdateImportance.DEFAULT, savedAt.minus(Duration.ofMinutes(1)))))

  /** Destination credentials are stripped before logging and mailing. */
  val credentials: DatabaseConfigWithCredentials =
    DatabaseConfigWithCredentials("mysql", "db.example.invalid", "3306", "school", "private-user", "private-password")

  def session(mail: String = student.mail): SessionData = SessionData(savedAt, Map(
    context(workbook.workbookId.text, essay.keyForSerialization) -> essayHistory,
    context(workbook.workbookId.text, quiz.keyForSerialization) -> quizHistory,
    context(workbook.workbookId.text, untouched.keyForSerialization) -> untouchedHistory,
    context("another-workbook", essay.keyForSerialization) -> quizHistory),
    student.copy(mail = mail),
    Some(UserConfig(Seq(SyncInformation(SyncDestinationBasedOnHistoryDatabase(credentials, DatabaseHistoryFormat.BlobFormat, buffered = false))), isOnlineAccount = true)),
    AllWorkbookInfo(workbook, WorkbookConfig(None), Map.empty))

  /** The same session with an unreadable stored history for the essay. */
  def sessionWithUnreadableEssay: SessionData = {
    val stored = session()
    stored.copy(knownUsageData = stored.knownUsageData.updated(
      context(workbook.workbookId.text, essay.keyForSerialization), InteractionHistoryJson(TextInteractionFormat, "{\"not\": \"a history\"}")))
  }
}
