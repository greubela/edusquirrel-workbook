package it.evadid.homepage.workbook.content

import it.evadid.workbook.interactions.programming.state.{GdpDeployedData, ProgrammingState}
import it.evadid.workbook.history.events.{AnswerChangedEvent, FeedbackEvent}
import munit.FunSuite

import scala.scalajs.js

/** A session file the version deployed for the GdP course wrote (core's `gdp-deployed` samples) continues in the current
  * GdP workbook, in the browser: its histories, user and open section are read, its answers from their program text,
  * and its feedback finds them.
  */
class GdpDeployedSessionSpec extends FunSuite {
  private val json = js.Dynamic.global.require("fs")
    .readFileSync("modules/core/shared/src/test/resources/gdp-deployed/samples/SessionData-2026GdP1.json", "utf8").asInstanceOf[String]
  private val gdp = CreateGdp1Workbook(null)

  test("a deployed GdP session continues in the current GdP workbook with all its events") {
    val session = GdpDeployedData.session(json, id => Option.when(id == gdp.workbookId)(gdp.createEverything))
      .getOrElse(fail("the deployed session file was not read"))
    assertEquals(session.workbookInfo.loadedWorkbook.workbookId, gdp.workbookId)
    assertEquals(session.workbookInfo.config.activeSection.map(_.elementId), Some("2026GdP1-overview"))
    val saved = ujson.read(json)("knownUsageData").arr
    assertEquals(session.knownUsageData.size, saved.size)
    session.knownUsageData.values.foreach { stored =>
      val history = stored.toTyped
      val answers = history.answerEvents.map(history.stateOf)
      assert(history.answerEvents.forall(_.newState.isInstanceOf[ProgrammingState]))
      assert(history.events.values.forall(event => answers(history.stateOf(event))), "feedback finds its answer")
      assert(history.events.values.exists(_.isInstanceOf[FeedbackEvent[?]]))
      // Programs are held unconverted under that version's reference; other answers keep it beside their own.
      assert(history.answerEvents.forall((event: AnswerChangedEvent[?]) =>
        GdpDeployedData.isDeployed(event.newState) || event.gdpDeployedReference.nonEmpty))
    }
    assertEquals(session.knownUsageData.values.map(_.toTyped.size).sum,
      saved.map(_(1)("historyJson")("events")("values").arr.size).sum)
  }
}
