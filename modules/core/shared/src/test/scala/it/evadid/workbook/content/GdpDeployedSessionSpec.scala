package it.evadid.workbook.content

import it.evadid.vm.state.GdpDeployedProgram

import it.evadid.workbook.abstractions.ElementId
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.programming.GdpDeployedData
import it.evadid.workbook.history.events.AnswerEvent
import it.evadid.workbook.review.{ReviewDecisions, ReviewFacts, ReviewedSubmission, Submission}
import it.evadid.workbook.session.SessionData
import it.evadid.workbook.elements.display.{ContentDisplay, UnreadableElement}
import it.evadid.core.util.io.JsonText
import munit.FunSuite

import it.evadid.core.util.io.TestFiles

/** A Monks session file the version deployed for the GdP course wrote (core's `gdp-deployed` samples) continues in the
  * current Monks workbook, in the browser: its histories, user and open section are read, its programs from their
  * text, and its feedback finds its answers.
  */
class GdpDeployedSessionSpec extends FunSuite {
  private val json = TestFiles.read("modules/core/shared/src/test/resources/gdp-deployed/samples/SessionData-MonksWorkbook.json")
  private val monks = CreateMonksWorkbook()

  test("a deployed Monks session continues in the current Monks workbook with all its events but its runs, hints and gradings") {
    val session = GdpDeployedData.session(json, id => Option.when(id == monks.workbookId)(monks.createEverything))
      .getOrElse(fail("the deployed session file was not read"))
    assertEquals(session.workbookInfo.loadedWorkbook.workbookId, monks.workbookId)
    assertEquals(session.workbookInfo.config.activeSection.map(_.elementId), Some(ElementId("finishTitle")))
    val saved = ujson.read(json)("knownUsageData").arr
    assertEquals(session.knownUsageData.size, saved.size)
    // Each history belongs to an interaction of the current workbook, in that interaction's format.
    val interactions = monks.createWorkbook.allInteractionsInThisInstance.map(element => element.elementId -> element.interactionFormat).toMap
    session.knownUsageData.foreach { (context, stored) =>
      assertEquals(interactions.get(ElementId(context.keyForSerialisation.stripSuffix("_history"))), Some(stored.format), context.toString)
      val history = stored.toTyped
      val answers = history.answerEvents.map(history.stateOf)
      assert(history.events.values.forall(event => answers(history.stateOf(event))), s"$context: feedback finds its answer")
      // Programs are held unconverted under that version's reference.
      history.answerEvents.foreach((event: AnswerEvent[?]) => event.newState match {
        case program: ProgrammingState => assert(GdpDeployedProgram.isDeployed(program), context.toString)
        case _ => ()
      })
    }
    // Every event is read but that version's runs, hints and gradings.
    val withdrawn = Set("AnnotationRequestedEvent", "AnnotationGeneratedEvent", "ScaffoldingStartedEvent", "ScaffoldingCompletedEvent",
      "GradingStartedEvent", "GradingCompletedEvent")
    assertEquals(session.knownUsageData.values.map(_.toTyped.size).sum,
      saved.map(_(1)("historyJson")("events")("values").arr.count(event => !withdrawn(event("$type").str))).sum)
  }

  test("a session whose saved definition holds an unreadable element continues in the current definition") {
    import it.evadid.workbook.session.user.{User, UserId}
    val current = monks.createEverything
    val shown = current.loadedWorkbook.allChildrenFullSubtree.collectFirst { case display: ContentDisplay => display.elementId.text }
      .getOrElse(fail("the Monks workbook shows no content"))
    val written = JsonText.write(SessionData(java.time.Instant.EPOCH, Map.empty, User("", UserId("u"), ""), None, current))
      .replace(s"ContentDisplay/$shown)", s"RemovedElement/$shown)")
      .replace(s"\"elementId\":\"$shown\",\"$$type\":\"ContentDisplay\"", s"\"elementId\":\"$shown\",\"$$type\":\"RemovedElement\"")
    assertEquals(UnreadableElement.in(SessionData.readFile(written, _ => None).get.workbookInfo.loadedWorkbook).map(_.elementId.text), List(shown))
    assertEquals(SessionData.readFile(written, id => Option.when(id == monks.workbookId)(current)).get.workbookInfo.loadedWorkbook, current.loadedWorkbook)
  }

  test("the Monks grading scheme reviews a deployed session: written before the update, the reviewer's criteria open") {
    val session = SessionData.readFile(json, id => Option.when(id == monks.workbookId)(monks.createEverything)).get
    val scheme = monks.reviewScheme.getOrElse(fail("the Monks workbook has no grading scheme"))
    val reviewed = ReviewedSubmission(ReviewFacts(Submission("deployed.eva", session), Map.empty), scheme)
    assert(reviewed.submission.writtenBeforeUpdate)
    // Before the editor tasks and the snowflake are graded again, only the questions and the table are decided.
    val decided = scheme.criteria.filter(criterion => reviewed.automatic(criterion.id).isDefined).map(_.id)
    assertEquals(decided, Seq("storyAll", "storyTries", "towerAll", "towerTries", "kochTable", "kochTries"))
    assertEquals(reviewed.open(ReviewDecisions.empty).size, scheme.criteria.size - decided.size)
    assertEquals(scheme.points, 20)
  }

  test("a current session whose stored definition holds a removed element type continues in the current workbook") {
    val current = SessionData.readFile(json, id => Option.when(id == monks.workbookId)(monks.createEverything)).get
    val written = JsonText.write(current)
    val stale = written.replaceFirst("\"ContentDisplay\"", "\"LanguageMapBasedWorkbookImageElement\"")
    assert(stale != written && UnreadableElement.in(JsonText.read[SessionData](stale).workbookInfo.loadedWorkbook).nonEmpty,
      "the stored definition holds an unreadable element")
    val continued = SessionData.readFile(stale, id => Option.when(id == monks.workbookId)(monks.createEverything))
      .getOrElse(fail("the session was not continued"))
    assertEquals(continued.workbookInfo.loadedWorkbook.workbookId, monks.workbookId)
    assertEquals(continued.knownUsageData.keySet, current.knownUsageData.keySet)
    assertEquals(continued.userInfo, current.userInfo)
  }
}
