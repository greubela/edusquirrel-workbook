package it.evadid.workbook.interactions.choice

import it.evadid.workbook.interactions.ItemFeedback
import it.evadid.workbook.abstractions.ElementId
import java.time.Instant

import it.evadid.workbook.support.OfflineController
import it.evadid.workbook.sync.{UpdateImportance}

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction.*
import it.evadid.workbook.serialization.WorkbookElementFactory
import it.evadid.workbook.support.TestExecutionContext
import munit.FunSuite
import scala.concurrent.ExecutionContext
import it.evadid.core.util.io.JsonText

class WorkbookContentChoiceInteractionSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private def id(s: String) = LanguageMapContentId(s"test/$s")

  private val texts = (0 to 2).map(i => id(s"option$i"))
  private def content(index: Int) = WorkbookContent(texts(index))
  private val single = WorkbookContentChoiceInteraction.of(ElementId("single"), id("prompt"), texts, expected = Some(Seq(0)))
  private val multiple = WorkbookContentChoiceInteraction.of(ElementId("multi"), id("prompt"), texts, multiple = true, expected = Some(Seq(0, 1)))

  private def selected(e: WorkbookContentChoiceInteraction, indices: Int*) = indices.foldLeft(e.defaultValue)((s, i) => e.select(s, i, true))

  private def grade(e: WorkbookContentChoiceInteraction, state: ChoiceState) = e.gradingElements.head.resultFor(state, TestExecutionContext())

  test("single selection replaces the previous choice; stale unchecking is ignored") {
    val state = selected(single, 0, 1)
    assertEquals(state.selected, Seq(content(1)))
    assert(single.isSelected(state, 1) && !single.isSelected(state, 0))
    assertEquals(single.select(state, 0, false), state)
    assert(!single.select(state, 1, false).isAnswered)
  }
  test("multiple choices retain selection and deselection events without duplicate selections") {
    val state = selected(multiple, 1, 0)
    assertEquals(state.selected.toSet, Set(content(0), content(1)))
    assertEquals(multiple.select(state, 0, true), state)
    assertEquals(multiple.select(state, 0, false).selected, Seq(content(1)))
  }
  test("the grader compares the selection with the expected options and explains the chosen option") {
    val explained = single.copy(options = single.options.updated(2, single.options(2).copy(feedback = ItemFeedback(Some(id("wrong2")), Some(id("why2"))))))
    for {
      right <- grade(single, selected(single, 0))
      wrong <- grade(single, selected(single, 2))
      wrongExplained <- grade(explained, selected(explained, 2))
      empty <- grade(single, single.defaultValue)
      partial <- grade(multiple, selected(multiple, 1))
      complete <- grade(multiple, selected(multiple, 1, 0))
      extra <- grade(multiple, selected(multiple, 1, 0, 2))
    } yield {
      assertEquals(right.verdict, Some(Verdict.Correct))
      assertEquals(right.feedbackInformation, Some(WorkbookContent(ChoiceGrader.correct)))
      assertEquals(wrong.verdict, Some(Verdict.Incorrect))
      assertEquals(wrong.feedbackInformation, Some(WorkbookContent(ChoiceGrader.tryAgain)))
      assertEquals(wrongExplained.feedbackInformation, Some(WorkbookContent.CombinedContent(Seq(WorkbookContent(id("wrong2"))))), "a wrong choice shows its feedback when chosen wrongly")
      assertEquals(empty.verdict, Some(Verdict.Incorrect))
      assertEquals(partial.verdict, Some(Verdict.PartiallyCorrect))
      assertEquals(complete.verdict, Some(Verdict.Correct))
      assertEquals(extra.verdict, Some(Verdict.Incorrect))
      assertEquals(multiple.wrongParts(selected(multiple, 1, 2)), Set(2))
    }
  }
  test("a choice without expected options records answers without a grader, single or multiple") {
    for (survey <- Seq(single, multiple).map(_.copy(expected = None))) {
      assert(survey.gradingElements.isEmpty)
      assert(selected(survey, 0).isAnswered)
      assertEquals(survey.wrongParts(selected(survey, 0)), Set.empty[Int])
    }
  }
  test("invalid choices and foreign restored states are rejected") {
    intercept[IllegalArgumentException](single.copy(options = Seq.empty))
    intercept[IllegalArgumentException](single.copy(options = single.options :+ single.options.head))
    intercept[IllegalArgumentException](single.copy(expected = Some(Seq.empty)))
    intercept[IllegalArgumentException](single.copy(expected = Some(Seq(0, 1))))
    intercept[IllegalArgumentException](single.copy(expected = Some(Seq(3))))
    intercept[IllegalArgumentException](multiple.copy(expected = Some(Seq(1, 1))))
    intercept[IllegalArgumentException](single.select(single.defaultValue, -1, true))
    intercept[IllegalArgumentException](single.select(single.defaultValue, 3, true))
    intercept[IllegalArgumentException](single.validateState(selected(multiple, 0, 1)))
    intercept[IllegalArgumentException](single.validateState(ChoiceState(Seq(ChoiceSelectedEvent(Instant.now(), WorkbookContent(id("foreign")))))))
  }
  test("a right option's explanation shows once the choice is right, a wrong option's when it is chosen") {
    val built = WorkbookContentChoiceInteraction.of(ElementId("of"), id("q"), Seq(id("a"), id("b")), expected = Some(Seq(0)),
      explanations = Map(0 -> id("ea"), 1 -> id("eb")))
    assertEquals(built.options.map(_.feedback), Seq(ItemFeedback(explanation = Some(id("ea"))), ItemFeedback(wrongFeedback = Some(id("eb")))))
  }
  test("definitions, event states and grader results use the current registered codecs") {
    val explained = multiple.copy(options = multiple.options.map(_.copy(feedback = ItemFeedback(explanation = Some(id("why"))))), hintCards = Seq(id("hint")))
    for (exercise <- Seq(single, multiple, multiple.copy(expected = None), explained);
         serializer <- Seq(WorkbookElementFactory.serializerRefBasedJson, WorkbookElementFactory.serializerConstructorLike))
      assertEquals(serializer.deserialize(serializer.serialize(exercise)), exercise)
    assert(!WorkbookElementFactory.serializerRefBasedJson.serialize(single).contains("hintCards"))
    val state = selected(multiple, 0, 1)
    val format = multiple.interactionFormat
    assertEquals(format.stateSerializer.deserialize(format.stateSerializer.serialize(state)), state)
    val answers = OfflineController.of(multiple)
    answers.setStateFromUserInteraction(multiple, state, UpdateImportance.MAJOR)
    answers.feedback(multiple).getOrCalculateGrading(true).map { result =>
      val history = answers.currentHistory(multiple)
      val restored = format.historySerializer.deserialize(format.historySerializer.serialize(history))
      assertEquals(restored, history)
      assertEquals(restored.gradingForState(multiple.gradingElements, state).testsWithResults.head.verdict, Some(Verdict.Correct))
    }
  }
  test("an answer written by the version deployed for the Monks workbook reads as the options it selected") {
    // Its events held whole options, with their grading.
    val deployed = """{"selectionEvents":[
      {"timestamp":"2026-03-01T10:00:00Z","selected":{"content":{"$type":"IdBasedContent","id":"LangMapId(test/option1)"},"gradingForChoice":{"answerCorrectness":"Correct","feedbackIfChosen":"LangMapId(test/f)"}}},
      {"timestamp":"2026-03-01T10:00:01Z","selected":{"content":{"$type":"IdBasedContent","id":"LangMapId(test/option1)"},"gradingForChoice":null},"isSelected":false},
      {"timestamp":"2026-03-01T10:00:02Z","selected":{"content":{"$type":"IdBasedContent","id":"LangMapId(test/option2)"}}}]}"""
    val state = JsonText.read[ChoiceState](deployed)
    assertEquals(state.selected, Seq(content(2)))
    assertEquals(state.selectionEvents.map(_.isSelected), Seq(true, false, true))
  }
}
