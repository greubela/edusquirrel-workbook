package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic

import it.evadid.workbook.abstractions.ElementId

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory
import it.evadid.core.util.logging.BasicLogger
import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.{AnswerChangedEvent, InteractionEvent, InteractionEvents}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.sync.model.InteractionHistoryJson

import java.time.Instant

/** A stored history with an incomplete event does not stop the page: its exercise shows its default answer, the
  * others their restored ones, and the event is reported.
  */
class MalformedHistoryRenderingSpec extends UiDomSuite {
  private type Text = TextInteractionFormat.type

  private def record(answer: String, change: (String, ujson.Value) => ujson.Value = (_, value) => value): InteractionHistoryJson = {
    val history = InteractionHistory(TextInteractionFormat, InteractionEvents(Set[InteractionEvent[Text]](
      AnswerChangedEvent[Text](answer, Instant.now().plusSeconds(60), UpdateImportance.MAJOR))))
    val json = ujson.read(InteractionHistoryJson.fromHistory(TextInteractionFormat, history).historyJson.render())
    val event = json("events")("values")(0).obj.toSeq.map((key, value) => key -> change(key, value))
    InteractionHistoryJson(TextInteractionFormat, ujson.Obj("events" -> ujson.Obj("values" -> ujson.Arr(ujson.Obj.from(event)))))
  }

  for field <- Seq("timestamp", "newState", "updateImportance", "eventId") do
    test(s"an exercise whose stored history has a null $field renders its default answer; the others render theirs") {
      val essay = TextInteraction(ElementId("broken-essay"))
      val note = TextInteraction(ElementId("restored-note"))
      inOpenWorkbook(essay, note) {
        val logger = BasicLogger()
        val interactions = pageInfo.interactions
        interactions.restoreHistory(logger, essay, record("lost", (key, value) => if key == field then ujson.Null else value))
        interactions.restoreHistory(logger, note, record("restored"))
        mounted(div(HtmlRenderFactory.render(pageInfo, essay).getDomElement(), HtmlRenderFactory.render(pageInfo, note).getDomElement())) { root =>
          assertEquals(all(root, "textarea").map(valueOf), List(essay.defaultValue, "restored"))
          assertEquals(interactions.navigation(essay).current, essay.defaultValue)
          assertEquals(logger.getOut().split("Recovered from exception by: Left out an unreadable event of the history of broken-essay_history").length - 1, 1)
        }
      }
    }
}
