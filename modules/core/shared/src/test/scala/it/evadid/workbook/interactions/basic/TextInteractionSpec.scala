package it.evadid.workbook.interactions.basic

import it.evadid.workbook.abstractions.grading.AcceptedAnswer
import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.interactions.basic.TextInteraction.TextCheck
import it.evadid.workbook.serialization.WorkbookElementFactory
import it.evadid.workbook.support.TestExecutionContext
import it.evadid.workbook.sync.UpdateImportance
import munit.FunSuite

import scala.concurrent.ExecutionContext

class TextInteractionSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val explanation = LanguageMapContentId("test/why")
  private val checked = TextInteraction(ElementId("checked"), Some(TextCheck(AcceptedAnswer.spellings("String", "Zeichenkette"), Some(explanation))))

  private def check(answer: String) = checked.gradingElements.head.resultFor(answer, TestExecutionContext())

  test("a free text has no grader") {
    assert(TextInteraction(ElementId("free")).gradingElements.isEmpty)
  }
  test("a checked text accepts its listed spellings, ignoring surrounding spaces but not letter case") {
    for {
      right <- check("  Zeichenkette ")
      lowerCase <- check("string")
      empty <- check("")
    } yield {
      assertEquals(right.verdict, Some(Verdict.Correct))
      assertEquals(lowerCase.verdict, Some(Verdict.Incorrect))
      assertEquals(empty.verdict, Some(Verdict.Incorrect))
    }
  }
  test("its explanation is the feedback of every check, right or wrong") {
    for (right <- check("String"); wrong <- check("Zahl")) yield {
      assertEquals(right.feedbackInformation, Some(WorkbookContent(explanation)))
      assertEquals(wrong.feedbackInformation, Some(WorkbookContent(explanation)))
    }
  }
  test("a check is only run on request and may be repeated") {
    val grader = checked.gradingElements.head
    assert(!grader.shouldRunGrader(false, UpdateImportance.MAJOR))
    assert(grader.shouldRunGrader(true, UpdateImportance.MAJOR))
  }
  test("definitions round-trip, and a free text is written as before checks existed") {
    for (serializer <- Seq(WorkbookElementFactory.serializerRefBasedJson, WorkbookElementFactory.serializerConstructorLike);
         element <- Seq(checked, TextInteraction(ElementId("free"))))
      assertEquals(serializer.deserialize(serializer.serialize(element)), element)
    assert(!WorkbookElementFactory.serializerRefBasedJson.serialize(TextInteraction(ElementId("free"))).contains("check"))
  }
}
