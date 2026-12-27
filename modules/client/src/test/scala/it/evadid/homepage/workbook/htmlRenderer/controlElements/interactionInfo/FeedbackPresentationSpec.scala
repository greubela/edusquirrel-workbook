package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.info.interaction.GradingReporter
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.FeedbackPresentation.*
import it.evadid.workbook.abstractions.grading.{Assessment, GradedState, GradingResult, Verdict}
import it.evadid.workbook.abstractions.grading.GradingFixtures.*
import it.evadid.workbook.abstractions.feedback.FeedbackState
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.basic.TextInteraction.ContentForLlmInteraction
import it.evadid.workbook.reports.GradingSummary
import it.evadid.workbook.reports.GradedPart

class FeedbackPresentationSpec extends EditorDomSuite {
  private def criteria(count: Int) = TextInteraction(ElementId(s"criteria-$count"), llm = Some(TextInteraction.LlmHelp(LanguageMapContentId("test/task"), criteria = (1 to count).map(index => ContentForLlmInteraction(LanguageMapContentId(s"test/criterion$index"), Map.empty)).toList)))

  private def summary(exercise: TextInteraction, statuses: FeedbackState[Assessment[MessengerModel]]*) =
    GradingSummary(exercise.gradingElements, GradedState("", exercise.gradingElements.zip(statuses).map((grader, status) =>
      grader -> GradingResult[String, MessengerModel](grader, "", status)).toMap))

  test("rows keep partial credit apart from failures") {
    val exercise = criteria(6)
    val result = summary(exercise, assessed(Verdict.Correct), assessed(Verdict.PartiallyCorrect), assessed(Verdict.Incorrect),
      pending(), failed("x"), NotRequested)
    assertEquals(result.entries.map(_.tone), Seq(Tone.Correct, Tone.Partial, Tone.Incorrect, Tone.Pending, Tone.Error, Tone.Neutral))
    assertEquals(result.toneCounts, Tone.values.toSeq.map(_ -> 1))
  }

  test("the overall tone follows the strip: red until every required test passed") {
    val exercise = criteria(2)
    assertEquals(summary(exercise, assessed(Verdict.Correct), assessed(Verdict.Correct)).tone, Tone.Correct)
    assertEquals(summary(exercise, assessed(Verdict.Correct), assessed(Verdict.Incorrect)).tone, Tone.Incorrect)
    assertEquals(summary(exercise, assessed(Verdict.PartiallyCorrect), assessed(Verdict.Incorrect)).tone, Tone.Incorrect)
    assertEquals(summary(exercise, assessed(Verdict.Incorrect), assessed(Verdict.Incorrect)).tone, Tone.Incorrect)
    assertEquals(summary(exercise, pending(), assessed(Verdict.Correct)).tone, Tone.Pending)
    assertEquals(summary(exercise).tone, Tone.Neutral)
    assertEquals(summary(exercise, assessed(Verdict.Incorrect), assessed(Verdict.Incorrect)).toneCounts, Seq(Tone.Incorrect -> 2))
  }

  test("the action bar offers checking for graded exercises and hints only where a hint task exists") {
    val graded = criteria(1)
    val hinted = TextInteraction(ElementId("hinted"), llm = Some(TextInteraction.LlmHelp(LanguageMapContentId("test/task"), hints = Some(ContentForLlmInteraction(LanguageMapContentId("test/hint"), Map.empty)))))

    def buttons(exercise: TextInteraction): (Int, Int, Int) = {
      val panel = InteractionFeedbackPanel(pageInfo, exercise, GradingReporter(GradedPart.whole(exercise), pageInfo.interactions)).getDomElement()
      val close = mount(panel)
      try (panel.ref.querySelectorAll("button.feedback-action--primary").length,
        panel.ref.querySelectorAll("button.scaffolding-info").length, panel.ref.querySelectorAll(".feedback-grading").length)
      finally close()
    }

    assertEquals(buttons(graded), (1, 0, 1))
    assertEquals(buttons(hinted), (0, 1, 0))
  }
}
