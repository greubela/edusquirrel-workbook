package it.evadid.homepage.workbook

import it.evadid.workbook.abstractions.grading.GradingFixtures

import it.evadid.workbook.elements.WorkbookContent

import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp.fullInfo
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.HtmlSimpleTextInteractionRenderer
import it.evadid.workbook.abstractions.{ElementId, FeedbackEntity}
import it.evadid.workbook.history.{InteractionHistory, InteractionState}
import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
import it.evadid.workbook.sync.UpdateImportance
import java.time.Instant
import it.evadid.workbook.abstractions.grading.{GradingResult, Verdict}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.basic.TextInteraction.ContentForLlmInteraction
import org.scalajs.dom.HTMLButtonElement

class TextInputFeedbackRendererSpec extends EditorDomSuite {
  /** Opens the row `key` of the rail beside `root`'s interaction. */
  private def open(root: org.scalajs.dom.Element, key: String): org.scalajs.dom.Element = {
    root.querySelector(s".interaction-rail__entry[data-row='$key']").asInstanceOf[HTMLButtonElement].click()
    root.querySelector(".interaction-drawer")
  }

  /** The result rows of the open Test row. */
  private def shownEntries(root: org.scalajs.dom.Element): Seq[org.scalajs.dom.Element] = {
    val all = root.querySelectorAll(".interaction-drawer .feedback-entry")
    (0 until all.length).map(all(_))
  }

  private def hintExercise(id: String) = TextInteraction(ElementId(id), llm = Some(TextInteraction.LlmHelp(LanguageMapContentId("test/task"), hints = Some(ContentForLlmInteraction(LanguageMapContentId("test/hint"), Map.empty)))))

  test("a received hint stays in the hint row after the answer changes and follows the page language") {
    val previous = fullInfo.signals.languageSelection.now().human
    fullInfo.displayControl.changeHumanLanguage(English)
    val exercise = hintExercise("renderer-saved-hint")
    inOpenWorkbook(exercise) {
      val content = LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(English -> "English hint\nSecond line", German -> "Deutscher Hinweis"))
      fullInfo.interactions.updateHistory(exercise)(HintHistories.shown(_, "", content, exercise.scaffoldingElements.head.reference, FeedbackEntity.LlmEntity, Instant.now()))
      val element = HtmlSimpleTextInteractionRenderer.renderAppElement(fullInfo, exercise).getDomElement()
      val close = mount(element)
      try {
        assertEquals(element.ref.querySelector(".interaction-rail__badge").textContent, "1")
        val row = open(element.ref, "hint")
        assertEquals(row.querySelector(".feedback-hint-text").textContent, "English hint\nSecond line")
        assert(row.querySelector(".interaction-drawer__hint-title .ai-badge") != null)
        fullInfo.displayControl.changeHumanLanguage(German)
        assertEquals(row.querySelector(".feedback-hint-text").textContent, "Deutscher Hinweis")
        assertEquals(row.querySelectorAll(".interaction-drawer__hint-title .interaction-drawer__note").length, 0)
        fullInfo.interactions.updateHistory(exercise)(_.addState(InteractionState("changed answer", UpdateImportance.MAJOR, Instant.now().plusSeconds(1))))
        assertEquals(row.querySelector(".feedback-hint-text").textContent, "Deutscher Hinweis")
        assertEquals(row.querySelectorAll(".interaction-drawer__hint-title .interaction-drawer__note").length, 1, "the hint names its earlier answer")
      } finally {
        close();
        fullInfo.displayControl.changeHumanLanguage(previous)
      }
    }
  }

  test("the hint request is busy while a hint is made and never shows a failure's details") {
    val exercise = hintExercise("renderer-current-hint")
    inOpenWorkbook(exercise) {
      val element = HtmlSimpleTextInteractionRenderer.renderAppElement(fullInfo, exercise).getDomElement()
      val close = mount(element)
      val time = Instant.now()
      val reference = exercise.scaffoldingElements.head.reference

      def save(record: (InteractionHistory[TextInteractionFormat.type], Instant) => InteractionHistory[TextInteractionFormat.type],
          offset: Long): Unit = fullInfo.interactions.updateHistory(exercise)(record(_, time.plusSeconds(offset)))

      try {
        val row = open(element.ref, "hint")
        val button = row.querySelectorAll(".interaction-drawer__column")(2).querySelector("button").asInstanceOf[HTMLButtonElement]
        assertEquals(row.querySelectorAll(".feedback-hint-text").length, 0)
        save(HintHistories.requested(_, "", reference, FeedbackEntity.TestEntity, _), 1)
        assert(button.disabled)
        assertEquals(button.getAttribute("aria-busy"), "true")
        save(HintHistories.failed(_, "", "PRIVATE ERROR", reference, FeedbackEntity.TestEntity, _), 2)
        assert(!button.disabled)
        assert(!element.ref.textContent.contains("PRIVATE ERROR"))
        save(HintHistories.shown[TextInteractionFormat.type](_, "", LanguageMap.universalMap[HumanLanguage]("CURRENT HINT"), reference, FeedbackEntity.TestEntity, _), 3)
        assertEquals(row.querySelector(".feedback-hint-text").textContent, "CURRENT HINT")
      } finally close()
    }
  }

  test("each criterion renders its own saved feedback instead of repeating the first result") {
    val exercise = TextInteraction(ElementId("renderer-criteria"), llm = Some(TextInteraction.LlmHelp(LanguageMapContentId("test/task"), criteria = List("first", "second").map(id => ContentForLlmInteraction(LanguageMapContentId(s"test/$id"), Map.empty)))))
    inOpenWorkbook(exercise) {
      val results = exercise.gradingElements.zipWithIndex.map { (grader, index) =>
        GradingResult(grader, "", GradingFixtures.assessed(if index == 0 then Verdict.Correct else Verdict.PartiallyCorrect, Instant.now(), feedback = Some(WorkbookContent(LanguageMap.universalMap[HumanLanguage](s"Feedback for criterion $index")))))
      }
      fullInfo.interactions.updateHistory(exercise)(_.addGradings(results))
      val element = HtmlSimpleTextInteractionRenderer.renderAppElement(fullInfo, exercise).getDomElement()
      val close = mount(element)
      try {
        open(element.ref, "test")
        val displayed = shownEntries(element.ref)
        assertEquals(displayed.length, 2)
        assertEquals(displayed(0).querySelector(".feedback-text").textContent, "Feedback for criterion 0")
        assertEquals(displayed(1).querySelector(".feedback-text").textContent, "Feedback for criterion 1")
        assert(!element.ref.textContent.contains("Correct"))
        assert(!element.ref.textContent.contains("PartiallyCorrect"))
      } finally close()
    }
  }

  test("feedback for another answer is hidden and localization uses the shared fallback") {
    val exercise = TextInteraction(ElementId("renderer-stale"), llm = Some(TextInteraction.LlmHelp(LanguageMapContentId("test/task"), criteria = List(ContentForLlmInteraction(LanguageMapContentId("test/check"), Map.empty)))))
    inOpenWorkbook(exercise) {
      val grader = exercise.gradingElements.head
      val otherLanguage = if fullInfo.signals.languageSelection.now().human == English then German else English
      val wrongAnswer = GradingResult(grader, "another answer", GradingFixtures.assessed(Verdict.Correct, Instant.now(), feedback = Some(WorkbookContent(LanguageMap.universalMap[HumanLanguage]("Wrong answer feedback")))))
      val wrongLanguage = GradingResult(grader, "", GradingFixtures.assessed(Verdict.Correct, Instant.now(), feedback = Some(WorkbookContent(
        LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(otherLanguage -> "Wrong language feedback"))))))
      val element = HtmlSimpleTextInteractionRenderer.renderAppElement(fullInfo, exercise).getDomElement()
      val close = mount(element)
      try {
        open(element.ref, "test")
        // Use the correct event-based API - addGrading records the ended grading
        fullInfo.interactions.updateHistory(exercise)(_.addGrading(wrongAnswer))
        assertEquals(shownEntries(element.ref).length, 0, "the current answer is unchecked")
        assert(!element.ref.textContent.contains("Wrong answer feedback"))
        fullInfo.interactions.updateHistory(exercise)(_.addGrading(wrongLanguage))
        assertEquals(shownEntries(element.ref).length, 1)
        assert(element.ref.textContent.contains("Wrong language feedback"))
      } finally close()
    }
  }
}
