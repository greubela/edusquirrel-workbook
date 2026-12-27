package it.evadid.homepage.workbook

import it.evadid.workbook.abstractions.grading.GradingFixtures

import it.evadid.workbook.elements.WorkbookContent

import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp.fullInfo
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.TextInputWithScaffoldingAndGradingRenderer
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.InteractionFeedbackPanel
import it.evadid.workbook.abstractions.{ElementId, FeedbackEntity}
import it.evadid.homepage.control.info.interaction.GradingReporter
import it.evadid.workbook.history.{InteractionHistory, InteractionState}
import it.evadid.workbook.abstractions.InteractionFormat.TextInputWithLlmGradingAndScaffoldingFormat
import it.evadid.workbook.sync.UpdateImportance
import java.time.Instant
import it.evadid.workbook.abstractions.grading.{GradingResult, Verdict}
import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading
import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading.ContentForLlmInteraction
import org.scalajs.dom.HTMLButtonElement
import it.evadid.workbook.reports.GradedPart

class TextInputFeedbackRendererSpec extends EditorDomSuite {
  /** The result rows the panel shows, without those the rail's hover summary repeats. */
  private def shownEntries(root: org.scalajs.dom.Element): Seq[org.scalajs.dom.Element] = {
    val all = root.querySelectorAll(".feedback-entry")
    (0 until all.length).map(all(_)).filter(_.closest(".hover-box") == null)
  }

  private def hintExercise(id: String) = TextInputWithScaffoldingAndGrading(ElementId(id), LanguageMapContentId("test/task"),
    contentGrading = Nil, contentScaffolding = Some(ContentForLlmInteraction(LanguageMapContentId("test/hint"), Map.empty)))

  test("the below-exercise panel restores hints without grading and preserves a collapsed hint across language changes") {
    val previous = fullInfo.signals.languageSelection.now().human
    fullInfo.displayControl.changeHumanLanguage(English)
    val exercise = hintExercise("renderer-saved-hint")
    inOpenWorkbook(exercise) {
      val content = LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(English -> "English hint\nSecond line", German -> "Deutscher Hinweis"))
      fullInfo.interactions.updateHistory(exercise)(HintHistories.shown(_, "", content, exercise.scaffoldingElements.head.reference, FeedbackEntity.LlmEntity, Instant.now()))
      val element = TextInputWithScaffoldingAndGradingRenderer.renderAppElement(fullInfo, exercise).getDomElement()
      val close = mount(element)
      try {
        val panel = element.ref.querySelector(".feedback-panel .interaction-hint-panel")
        assert(!panel.hasAttribute("hidden"))
        assertEquals(panel.querySelector(".feedback-hint-text").textContent, "English hint\nSecond line")
        val details = panel
        assert(details.hasAttribute("open"))
        details.removeAttribute("open")
        fullInfo.displayControl.changeHumanLanguage(German)
        assertEquals(panel.querySelector(".feedback-hint-text").textContent, "Deutscher Hinweis")
        assert(!details.hasAttribute("open"))
        assertEquals(shownEntries(element.ref).length, 0)
      } finally {
        close();
        fullInfo.displayControl.changeHumanLanguage(previous)
      }
    }
  }

  test("the shared bottom panel shows only completed hints for the current answer") {
    val exercise = hintExercise("renderer-current-hint")
    inOpenWorkbook(exercise) {
      val context = fullInfo.workbookContextInformation
      val reporter = GradingReporter(GradedPart.whole(exercise), fullInfo.interactions)
      val element = InteractionFeedbackPanel(fullInfo, exercise, reporter).getDomElement()
      val close = mount(element)
      val time = Instant.now()

      def save(record: (InteractionHistory[TextInputWithLlmGradingAndScaffoldingFormat.type], Instant) => InteractionHistory[TextInputWithLlmGradingAndScaffoldingFormat.type],
          offset: Long): Unit = fullInfo.interactions.updateHistory(exercise)(record(_, time.plusSeconds(offset)))

      def shown(text: String) = HintHistories.shown[TextInputWithLlmGradingAndScaffoldingFormat.type](_, "", LanguageMap.universalMap[HumanLanguage](text), exercise.scaffoldingElements.head.reference, FeedbackEntity.TestEntity, _)

      try {
        val panel = element.ref.querySelector(".interaction-hint-panel")
        val button = element.ref.querySelector("button.scaffolding-info").asInstanceOf[HTMLButtonElement]
        assert(panel.hasAttribute("hidden"))
        save(HintHistories.requested(_, "", exercise.scaffoldingElements.head.reference, FeedbackEntity.TestEntity, _), 1)
        assert(button.disabled)
        assertEquals(button.getAttribute("aria-busy"), "true")
        assert(panel.hasAttribute("hidden"))
        save(HintHistories.failed(_, "", "PRIVATE ERROR", exercise.scaffoldingElements.head.reference, FeedbackEntity.TestEntity, _), 2)
        assert(!button.disabled)
        assert(panel.hasAttribute("hidden"))
        assert(!element.ref.textContent.contains("PRIVATE ERROR"))
        save(shown("CURRENT HINT"), 3)
        assert(!panel.hasAttribute("hidden"))
        assertEquals(panel.querySelector(".feedback-hint-text").textContent, "CURRENT HINT")
        fullInfo.interactions.updateHistory(exercise)(_.addState(InteractionState("changed answer", UpdateImportance.MAJOR, time.plusSeconds(4))))
        assert(panel.hasAttribute("hidden"))
        assertEquals(panel.querySelector(".feedback-hint-text").textContent, "")
        save(shown("LATE OLD HINT"), 5)
        assert(panel.hasAttribute("hidden"))
        fullInfo.interactions.updateHistory(exercise)(_.addState(InteractionState("", UpdateImportance.MAJOR, time.plusSeconds(6))))
        assert(!panel.hasAttribute("hidden"))
        assertEquals(panel.querySelector(".feedback-hint-text").textContent, "LATE OLD HINT")
      } finally close()
    }
  }

  test("each criterion renders its own saved feedback instead of repeating the first result") {
    val exercise = TextInputWithScaffoldingAndGrading(ElementId("renderer-criteria"), LanguageMapContentId("test/task"),
      contentGrading = List("first", "second").map(id => ContentForLlmInteraction(LanguageMapContentId(s"test/$id"), Map.empty)))
    inOpenWorkbook(exercise) {
      val results = exercise.gradingElements.zipWithIndex.map { (grader, index) =>
        GradingResult(grader, "", GradingFixtures.assessed(if index == 0 then Verdict.Correct else Verdict.PartiallyCorrect, Instant.now(), feedback = Some(WorkbookContent(LanguageMap.universalMap[HumanLanguage](s"Feedback for criterion $index")))))
      }
      fullInfo.interactions.updateHistory(exercise)(_.addGradings(results))
      val element = TextInputWithScaffoldingAndGradingRenderer.renderAppElement(fullInfo, exercise).getDomElement()
      val close = mount(element)
      try {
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
    val exercise = TextInputWithScaffoldingAndGrading(ElementId("renderer-stale"), LanguageMapContentId("test/task"),
      contentGrading = List(ContentForLlmInteraction(LanguageMapContentId("test/check"), Map.empty)))
    inOpenWorkbook(exercise) {
      val grader = exercise.gradingElements.head
      val otherLanguage = if fullInfo.signals.languageSelection.now().human == English then German else English
      val wrongAnswer = GradingResult(grader, "another answer", GradingFixtures.assessed(Verdict.Correct, Instant.now(), feedback = Some(WorkbookContent(LanguageMap.universalMap[HumanLanguage]("Wrong answer feedback")))))
      val wrongLanguage = GradingResult(grader, "", GradingFixtures.assessed(Verdict.Correct, Instant.now(), feedback = Some(WorkbookContent(
        LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(otherLanguage -> "Wrong language feedback"))))))
      val element = TextInputWithScaffoldingAndGradingRenderer.renderAppElement(fullInfo, exercise).getDomElement()
      val close = mount(element)
      try {
        // Use the correct event-based API - addGrading records the ended grading
        fullInfo.interactions.updateHistory(exercise)(_.addGrading(wrongAnswer))
        assertEquals(shownEntries(element.ref).length, 1)
        assert(!element.ref.textContent.contains("Wrong answer feedback"))
        fullInfo.interactions.updateHistory(exercise)(_.addGrading(wrongLanguage))
        assertEquals(shownEntries(element.ref).length, 1)
        assert(element.ref.textContent.contains("Wrong language feedback"))
      } finally close()
    }
  }
}
