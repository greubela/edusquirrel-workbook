package it.evadid.workbook.abstractions.grading

import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.workbook.interactions.gpt.TextInputLlmGrader
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.slideshow.SlideshowGrader
import it.evadid.workbook.interactions.table.TableCellGrader
import it.evadid.core.datastructures.number.{MeasureUnit, NumberUnit}
import it.evadid.workbook.serialization.WorkbookElementReference
import scala.collection.immutable.ListMap
import upickle.default.*

class GraderKeySpec extends munit.FunSuite {
  private val slide = WorkbookElementReference(ElementId("slide"), Some("ContentDisplay"))

  test("identical content has the same key regardless of instance, variable or list position") {
    val first = TextInteraction.ContentForLlmInteraction(LanguageMapContentId("test/first"), Map.empty)
    val second = first.copy(instructionForLlm = LanguageMapContentId("test/second"))
    val exercise = TextInteraction(ElementId("answer"), llm = Some(TextInteraction.LlmHelp(LanguageMapContentId("test/task"), criteria = List(first, second, first))))
    val keys = exercise.gradingElements.map(_.key)
    assertEquals(keys.head, keys.last)
    assert(keys.head != keys(1))
    assertEquals(exercise.copy(elementId = ElementId("other")).gradingElements.map(_.key), keys)
    assertEquals(exercise.copy(llm = exercise.llm.map(_.copy(criteria = List(second, first)))).gradingElements.map(_.key), List(keys(1), keys.head))
    val grader = exercise.gradingElements.collectFirst { case llm: TextInputLlmGrader => llm }.get
    assertEquals(read[TextInputLlmGrader](write(grader)).key, grader.key)
  }

  test("accepted spellings keep the saved form and key they had as plain texts; numbers add their own") {
    val spelled = TableCellGrader(0, AcceptedAnswer.spellings("a", "b"))
    val asTexts = ujson.Obj("type" -> "TableCellGrader", "parameters" -> ujson.Obj("index" -> ContentIdentity.json(0),
      "expected" -> ContentIdentity.json(Seq("a", "b"))))
    assertEquals(spelled.key, ContentIdentity.key(asTexts))
    assertEquals(ujson.read(write(spelled)), ujson.Obj("index" -> 0, "expected" -> ujson.Arr("a", "b")))
    val numbered = TableCellGrader(0, AcceptedAnswer.Number(BigDecimal("2.4"), BigDecimal("0.5"), MeasureUnit.parse("kWh").map(NumberUnit.Measure(_))) +: spelled.expected)
    assertEquals(read[TableCellGrader](write(numbered)), numbered)
    assert(numbered.key != spelled.key)
  }

  test("map iteration order does not affect the content identity") {
    val one = LanguageMapContentId("test/one")
    val two = LanguageMapContentId("test/two")
    val criteria = TextInteraction.ContentForLlmInteraction(one, ListMap(one -> two, two -> one))
    val grader = TextInputLlmGrader(one, None, criteria)
    val reordered = grader.copy(gradeData = criteria.copy(goodExampleInteractions = ListMap(two -> one, one -> two)))
    assertEquals(grader.key, reordered.key)
    assert(grader.copy(exerciseText = two).key != grader.key)
  }

  test("content identity uses the same SHA-256 vector on JVM and JavaScript") {
    assertEquals(SlideshowGrader(Seq(slide), false).key, "sha256:627cc69e58e804d7036f420ae363e951c4fc6eb86825ca2d99ab34e634190265")
  }

  test("a key is the grader's persisted type and parameters, not its class name") {
    assertEquals(SlideshowGrader(Seq(slide), false).key, ContentIdentity.key(
      ujson.Obj("type" -> "SlideshowGrader", "parameters" -> ujson.Obj(
        "panels" -> ujson.Obj("sequence" -> ujson.Arr(ujson.Obj("constructor" -> "WorkbookElementReference", "parameters" -> ujson.Obj(
          "referencedId" -> "slide",
          "referencedType" -> ujson.Obj("constructor" -> "Some", "parameters" -> ujson.Obj("value" -> "ContentDisplay")))))),
        "isRequired" -> false))))
  }

  test("graders of one type differ by their parameters, so two unit tests get two keys") {
    import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
    val first = ProgrammingUnitTestGrader("first", "assert f() == 1")
    val second = ProgrammingUnitTestGrader("second", "assert f() == 1")
    val otherCode = first.copy(pythonTestCode = "assert f() == 2")
    assertEquals(List(first, second, otherCode).map(_.key).distinct.size, 3)
    assertEquals(first.copy().key, first.key)
  }
}
