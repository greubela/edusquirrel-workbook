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

  // The criteria are judged by an AI, so their correct results take its tone.
  test("rows keep partial credit apart from failures") {
    val exercise = criteria(6)
    val result = summary(exercise, assessed(Verdict.Correct), assessed(Verdict.PartiallyCorrect), assessed(Verdict.Incorrect),
      pending(), failed("x"), NotRequested)
    assertEquals(result.entries.map(_.tone), Seq(Tone.CorrectByAi, Tone.Partial, Tone.Incorrect, Tone.Pending, Tone.Error, Tone.Neutral))
    assertEquals(result.toneCounts, Tone.values.toSeq.filterNot(_ == Tone.Correct).map(_ -> 1))
  }

  test("the overall tone follows the strip: red until every required test passed") {
    val exercise = criteria(2)
    assertEquals(summary(exercise, assessed(Verdict.Correct), assessed(Verdict.Correct)).tone, Tone.CorrectByAi)
    assertEquals(summary(exercise, assessed(Verdict.Correct), assessed(Verdict.Incorrect)).tone, Tone.Incorrect)
    assertEquals(summary(exercise, assessed(Verdict.PartiallyCorrect), assessed(Verdict.Incorrect)).tone, Tone.Incorrect)
    assertEquals(summary(exercise, assessed(Verdict.Incorrect), assessed(Verdict.Incorrect)).tone, Tone.Incorrect)
    assertEquals(summary(exercise, pending(), assessed(Verdict.Correct)).tone, Tone.Pending)
    assertEquals(summary(exercise).tone, Tone.Neutral)
    assertEquals(summary(exercise, assessed(Verdict.Incorrect), assessed(Verdict.Incorrect)).toneCounts, Seq(Tone.Incorrect -> 2))
  }

  test("the rail offers the Test row with graders and the Tipp row with scaffolders, then Sync and Verlauf") {
    val graded = criteria(1)
    val hinted = TextInteraction(ElementId("hinted"), llm = Some(TextInteraction.LlmHelp(LanguageMapContentId("test/task"), hints = Some(ContentForLlmInteraction(LanguageMapContentId("test/hint"), Map.empty)))))

    def rows(exercise: TextInteraction): Seq[String] =
      InteractionRows.of(pageInfo, GradedPart.whole(exercise), GradingReporter(GradedPart.whole(exercise), pageInfo.interactions, () => ()), Nil).map(_.key)

    inOpenWorkbook(graded, hinted) {
      assertEquals(rows(graded), Seq("test", "sync", "history"))
      assertEquals(rows(hinted), Seq("hint", "sync", "history"))
    }
  }
}
