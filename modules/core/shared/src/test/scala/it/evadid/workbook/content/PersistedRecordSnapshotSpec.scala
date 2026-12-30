package it.evadid.workbook.content

import it.evadid.workbook.sync.Application
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.core.datastructures.language.{AppLanguage, LanguageMapContentId}
import it.evadid.workbook.session.user.{EvacuationEditorConfig, FractionalCodeEditorConfig, FractionalEditorMode, UmlDisplayConfig, User, UserConfig}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.{AnswerChangedEvent, EventId}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.session.{AllWorkbookInfo, SessionData, WorkbookConfig}
import it.evadid.workbook.sync.{SyncContext, UpdateImportance}
import it.evadid.workbook.sync.model.InteractionHistoryJson
import upickle.default.*

import java.time.Instant
import it.evadid.core.util.io.Snapshots
import it.evadid.evacuation.evacuationFlow.algorithm.strategy.EvacuationFlowStrategy
import java.nio.charset.StandardCharsets

/** Saved user configurations, session files and reviews, compared with reference files like [[PersistedHistorySnapshotSpec]].
  * Rewrite them with `UPDATE_PERSISTED_SNAPSHOTS=1 sbt coreJVM/testOnly *PersistedRecordSnapshotSpec`.
  */
class PersistedRecordSnapshotSpec extends munit.FunSuite {
  private val directory = "modules/core/shared/src/test/resources/persisted-records"
  private val time = Instant.parse("2026-11-28T12:00:00Z")

  /** Every part of the format written: the structure editors' and the evacuation simulators' configuration and the
    * preferred languages differ from their defaults.
    */
  private val config = UserConfig.defaults(isLocalAccount = false).copy(structureEditorConfig =
    FractionalCodeEditorConfig(FractionalEditorMode.Uml, UmlDisplayConfig(shouldShowPrivateMembers = true), showFlowchartGutter = false),
    evacuationConfig = EvacuationEditorConfig(playbackSpeed = 5, loop = true, strategy = EvacuationFlowStrategy.values.last),
    preferredHumanLanguage = Some(AppLanguage.German), preferredProgrammingLanguage = Some(AppLanguage.Java))
  private val session = {
    val answer = TextInteraction(ElementId("answer"))
    val section = WorkbookSection(ElementId("section"), WorkbookSectionMetadata(LanguageMapContentId("snapshot/section")), Seq(answer))
    val workbook = Workbook(WorkbookId("snapshot-workbook"), WorkbookMetadata(Set(User("Author", UserId("author"), "author@example.invalid")), Set.empty,
      LanguageMapContentId("snapshot/title"), LanguageConfig(Seq(AppLanguage.English))), Seq(section))
    val format = answer.interactionFormat
    val history = InteractionHistory.empty(format).addEvent(AnswerChangedEvent(answer.defaultValue, time, UpdateImportance.MAJOR,
      EventId("00000000-0000-4000-8000-000000000001")))
    SessionData(time, Map(SyncContext(Application.Edusquirrel, Some(WorkbookId("scenario")), UserId("student"), answer.keyForSerialization) -> InteractionHistoryJson.fromHistory(format, history)),
      User("Student", UserId("student"), "student@example.invalid"), Some(config.withoutCredentials),
      AllWorkbookInfo(workbook, WorkbookConfig(Some(section)), Map("section" -> 5.0)))
  }

  private def matches(name: String, written: String): Boolean = Snapshots.matches(s"$directory/$name.json", written)

  test("saved user configurations keep their persisted schema") {
    assert(matches("UserConfig", ujson.read(config.toJson).render(indent = 2) + "\n"), "persisted schema changed; see the spec's comment")
    assertEquals(read[UserConfig](config.toJson), config)
  }

  test("saved reviews keep their persisted schema") {
    import it.evadid.core.util.io.zip.ZipArchive
    import it.evadid.workbook.abstractions.{GraderReference, InteractionFormat}
    import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackRecord}
    import it.evadid.workbook.abstractions.grading.{Assessment, Verdict}
    import it.evadid.workbook.history.events.FeedbackEndedEvent
    import it.evadid.workbook.review.{ReviewArchive, ReviewDecisions}
    import scala.concurrent.ExecutionContext.Implicits.global
    val answer = TextInteraction(ElementId("answer"))
    val format = answer.interactionFormat
    val grading = InteractionHistory.empty(format).addEvent(FeedbackEndedEvent[format.type](FeedbackRecord(InteractionFormat.gradingSource(format, GraderReference("check")),
      InteractionFormat.referenceOf(format, answer.defaultValue), FeedbackOutcome.Completed(Assessment(Verdict.Correct)), time), UpdateImportance.MAJOR,
      EventId("00000000-0000-4000-8000-000000000002")))
    val review = ReviewArchive(Seq("Abgaben.zip" -> Array[Byte](1, 2)),
      ReviewDecisions(Map(("student.eva", "style") -> true), Map("student.eva" -> "Sauber")),
      Map(("student.eva", answer.elementId) -> InteractionHistoryJson.fromHistory(format, grading)))
    ZipArchive.files(review.write(time), ZipArchive.Limits.Projects).map { files =>
      assertEquals(files.map(_._1), Vector(ReviewArchive.ReviewFile, "files/1-Abgaben.zip"))
      assert(matches("SavedReview", new String(files.head._2, StandardCharsets.UTF_8) + "\n"),
        "persisted schema changed; see the spec's comment")
    }
  }

  test("saved session files keep their persisted schema") {
    val json = write(session, indent = 2) + "\n"
    assert(matches("SessionData", json), "persisted schema changed; see the spec's comment")
    assertEquals(read[SessionData](json).knownUsageData, session.knownUsageData)
  }
}
