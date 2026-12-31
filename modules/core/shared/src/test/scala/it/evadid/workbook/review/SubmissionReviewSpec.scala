package it.evadid.workbook.review

import it.evadid.workbook.sync.Application
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget

import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.AppLanguage.{English, Java}
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.workbook.session.user.User
import it.evadid.core.util.io.Spreadsheet
import it.evadid.core.util.io.zip.ZipArchive
import it.evadid.workbook.abstractions.InteractionFormat.AssignmentInteractionFormat
import it.evadid.workbook.abstractions.grading.{Assessment, GradingFixtures, GradingResult, Verdict}
import it.evadid.workbook.abstractions.feedback.FeedbackState
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.history.{InteractionHistory, InteractionState}
import it.evadid.workbook.interactions.assignment.{AssignmentInteraction, AssignmentState}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.programming.GdpDeployedFixtures
import it.evadid.workbook.session.{AllWorkbookInfo, SessionData, WorkbookConfig}
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.workbook.sync.{SyncContext, UpdateImportance}
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import scala.concurrent.ExecutionContext.Implicits.global
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.core.util.time.InfoUtil
import it.evadid.workbook.reports.GradingSummary
import java.time.{LocalDateTime, ZoneOffset}
import java.util.UUID

/** A submitted session under review: what its answers tell, how a scheme and the reviewer's marks decide its points,
  * and the sheet it is downloaded as.
  */
class SubmissionReviewSpec extends FunSuite {
  private def id(key: String) = LanguageMapContentId(s"test/$key")

  private def at(minute: Int) = LocalDateTime.of(2026, 11, 30, 10, minute).toInstant(ZoneOffset.UTC)

  private val matching = AssignmentInteraction.matching(ElementId("monks-a4-match"), None, Seq(id("a"), id("b")).map(WorkbookContent.IdBasedContent.apply),
    Seq(id("x"), id("y")).map(WorkbookContent.IdBasedContent.apply), Some(Seq(0, 1)))
  private val program = ProgrammingExercise.recreateTurtleShape(ElementId("monks-e1"), ProgrammingState.fromRaw("class Zeichnung {}", Java), ShapeTarget.Drawing(TurtleGraphic(List.empty[TurtleCommand[Double]])))
  private val workbook = Workbook(WorkbookId("MonksWorkbook"), WorkbookMetadata(Set.empty, Set.empty, id("workbook"), LanguageConfig(List(English))),
    List(WorkbookSection(ElementId("section"), WorkbookSectionMetadata(id("section")), List(matching, program))))
  private val info = AllWorkbookInfo(workbook, WorkbookConfig(None), Map.empty)
  private val user = User("Alex Muster", UserId("alex"), "alex@example.invalid")

  private def checked(answers: (Seq[Int], Verdict, Int)*): InteractionHistory[AssignmentInteractionFormat.type] =
    answers.foldLeft(InteractionHistory.empty(AssignmentInteractionFormat)) { case (history, (rights, status, minute)) =>
      val state = AssignmentState(rights.map(Some(_)))
      history.addState(InteractionState(state, UpdateImportance.MAJOR, at(minute)))
        .addGrading(GradingResult(matching.gradingElements.head, state, GradingFixtures.assessed(status, at(minute), data = Some(0))))
    }

  private def session(history: InteractionHistory[AssignmentInteractionFormat.type]): SessionData =
    SessionData(at(30), Map(SyncContext(Application.Edusquirrel, Some(WorkbookId("MonksWorkbook")), user.id, matching.keyForSerialization) ->
      InteractionHistoryJson.fromHistory(AssignmentInteractionFormat, history)), user, None, info)

  private val scheme = ReviewScheme(Seq(ReviewSection(id("story"), Seq(
    ReviewCriterion("done", id("done"), 2, Seq(matching.elementId), facts => Some(facts.finished(Seq(matching.elementId)) == 1)),
    ReviewCriterion("tries", id("tries"), 1, Seq(matching.elementId), facts => Some(facts.failedChecks(Seq(matching.elementId)) <= 1)),
    ReviewCriterion("style", id("style"), 1, Seq(program.elementId), _ => None)))),
    Seq(ReviewDetail(id("first"), _.answer(AssignmentInteractionFormat, matching.elementId).flatMap(_.categoryByItem.head)
      .map(index => ReviewValue.Number(index + 1)))), Map.empty)

  test("a submission's answers tell what is finished, how often a check failed, and its points with the reviewer's marks") {
    val history = checked((Seq(1, 1), Verdict.PartiallyCorrect, 1), (Seq(1, 0), Verdict.Incorrect, 2), (Seq(0, 1), Verdict.Correct, 3))
    val text = upickle.default.write(session(history))
    val submission = Submission("alex.eva", SessionData.readFile(text, _ => None).get)
    val answer = submission.interaction(matching.elementId).get
    assert(answer.finished)
    assertEquals(answer.failedChecks, 2)
    assertEquals(answer.answerText, AnswerText("{\n  \"categoryByItem\": [\n    0,\n    1\n  ]\n}", None))
    assert(!submission.writtenBeforeUpdate)
    assertEquals(submission.interaction(program.elementId).map(_.answerText.language), Some(Some(Java)), "the starting program")

    val reviewed = ReviewedSubmission(ReviewFacts(submission, Map.empty), scheme)
    assertEquals(reviewed.automatic, Map("done" -> Some(true), "tries" -> Some(false), "style" -> None))
    assertEquals(reviewed.open(ReviewDecisions.empty).map(_.id), Seq("style"))

    def saved(time: String, state: ujson.Value) = ujson.Obj("$type" -> "AnswerChangedEvent", "timestamp" -> time,
      "updateImportance" -> "MAJOR", "eventId" -> UUID.randomUUID().toString, "newState" -> state)

    val withdrawn = ujson.Obj("events" -> ujson.Obj("values" -> ujson.Arr(
      saved("2026-12-07T15:28:04.000000000Z", ujson.Obj("value" -> ujson.Obj("modules" -> ujson.Arr(ujson.Obj("text" -> "class Later {}")),
        "dependencies" -> ujson.Arr("Withdrawn")))),
      saved("2026-12-07T15:25:00.000000000Z", ujson.Obj("value" -> "earlier")))))
    val unreadable = Submission("unreadable.eva", SessionData(at(30), Map(SyncContext(Application.Edusquirrel, Some(WorkbookId("MonksWorkbook")), user.id,
      matching.keyForSerialization) -> InteractionHistoryJson(AssignmentInteractionFormat, withdrawn)), user, None, info))
    val unread = unreadable.interaction(matching.elementId).get
    assert(unread.history.isFailure)
    assert(unread.shown && !unread.answered)
    assertEquals(unread.answerText, AnswerText("class Later {}", None), "the latest saved answer, shown as saved")
    assertEquals(ReviewedSubmission(ReviewFacts(unreadable, Map.empty), scheme).automatic.values.toSet, Set(Option.empty[Boolean]),
      "criteria showing an answer whose history could not be read are the reviewer's")
    val decisions = ReviewDecisions.empty.marked("alex.eva", "style", Some(true)).marked("alex.eva", "tries", Some(true))
      .noted("alex.eva", "Rekursion; sauber")
    assertEquals(reviewed.total(decisions), 4)
    assertEquals(reviewed.total(decisions.marked("alex.eva", "tries", None)), 3, "an unmarked criterion is decided by the scheme again")

    val grader = matching.gradingElements.head

    def regraded(states: FeedbackState[Assessment[Int]]*) = ReviewFacts(submission, Map(matching.elementId -> GradingSummary(
      states.zipWithIndex.map((state, index) => GradingSummary.Entry(index, grader,
        Some(GradingResult(grader, AssignmentState(Seq(None, None)), state)))))))
      .passedAgain(matching.elementId, _ => true)

    assertEquals(regraded(GradingFixtures.assessed(Verdict.Correct, at(4)), GradingFixtures.assessed(Verdict.PartiallyCorrect, at(4))), Some(false))
    assertEquals(regraded(GradingFixtures.assessed(Verdict.Correct, at(4)), GradingFixtures.failed("Unit-test execution failed", at(4))), None,
      "a check that could not judge the answer leaves the decision to the reviewer")

    val labels = Map("story" -> "Mönche", "done" -> "Erledigt", "tries" -> "Versuche", "style" -> "Stil", "first" -> "Erste")
    val rows = ReviewSheet.rows(scheme, Seq(reviewed), decisions, content => labels.getOrElse(content.entryKey, content.fullId))
    assertEquals(new String(Spreadsheet.csv(rows), UTF_8),
      "\uFEFFsubmissionreview/columnname;submissionreview/columnmail;submissionreview/columnsubmitted;submissionreview/columnupdate;" +
        "submissionreview/columntotal;Mönche;;;submissionreview/columndetails;submissionreview/columnnote;submissionreview/columnfile\r\n" +
        ";;;;;Erledigt;Versuche;Stil;Erste\r\n" +
        "submissionreview/rowpoints;;;;4;2;1;1\r\n" +
        s"Alex Muster;alex@example.invalid;${InfoUtil.datetimeFormattedInFull(at(30))};submissionreview/afterupdate;" +
        "4;2;1;1;1;\"Rekursion; sauber\";alex.eva\r\n")

    ZipArchive.files(Spreadsheet.ods(rows, ReviewSheet.sheetName, ReviewSheet.headerRows, at(30)), ZipArchive.Limits.Projects).map { files =>
      assertEquals(files.map(_._1), Vector("mimetype", "META-INF/manifest.xml", "content.xml"), "the media type comes first")
      val content = new String(files.last._2, UTF_8)
      assert(content.contains("""table:formula="of:=SUM([.F4:.H4])" office:value-type="float" office:value="4""""), content)
      assert(content.contains("<text:p>Rekursion; sauber</text:p>"), content)
    }
  }

  test("a review saved to continue it later reads back as its files, the reviewer's decisions and its gradings") {
    import it.evadid.workbook.abstractions.ExecutionContextInformation
    import it.evadid.workbook.abstractions.InteractionFormat.ProgrammingExerciseFormat
    val bytes = upickle.default.write(session(checked((Seq(0, 1), Verdict.Correct, 1)))).getBytes(UTF_8)
    val submission = Submission("alex.eva", SessionData.readFile(new String(bytes, UTF_8), _ => None).get)
    val regrade = ReviewRegrade(ProgrammingExerciseFormat, _ => true)
    val answer = submission.interaction(program.elementId).get
    val decisions = ReviewDecisions.empty.marked("alex.eva", "style", Some(false)).noted("alex.eva", "Rekursion fehlt")
    for {
      summary <- answer.regrade(regrade, ExecutionContextInformation.default)
      archive = ReviewArchive(Seq("Abgaben.zip" -> bytes), decisions, Map(("alex.eva", program.elementId) -> answer.regradedHistory(summary)))
      read <- ReviewArchive.read(archive.write(at(30)), ZipArchive.Limits.Projects)
      other <- ReviewArchive.read(bytes, ZipArchive.Limits.Projects)
    } yield {
      val saved = read.getOrElse(fail("the saved review was not recognized"))
      assertEquals(saved.files.map((name, content) => name -> content.toSeq), Seq("Abgaben.zip" -> bytes.toSeq))
      assertEquals(saved.decisions, decisions)
      val restored = answer.regraded(regrade, saved.regraded(("alex.eva", program.elementId)))
      assertEquals(restored.entries.map(entry => (entry.grader, entry.group)), summary.entries.map(entry => (entry.grader, entry.group)))
      assert(summary.entries.nonEmpty && summary.entries.forall(_.executed), summary)
      assertEquals(other, None, "a session file is no saved review")
    }
  }

  test("a session file the version deployed for the GdP course wrote is a submission from before the update") {
    val submission = Submission("deployed.eva",
      SessionData.readFile(GdpDeployedFixtures.read("samples/SessionData-MonksWorkbook.json"), _ => Some(info)).get)
    assert(submission.writtenBeforeUpdate)
    val e1 = submission.interaction(program.elementId).get
    assert(e1.answered)
    assertEquals(e1.answerText.language, Some(Java))
    assert(e1.answerText.text.contains("class"), e1.answerText.text)
    assert(SessionData.readFile("{}", _ => Some(info)).isFailure)
  }
}
