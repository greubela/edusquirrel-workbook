package it.evadid.workbook.interactions.table

import it.evadid.workbook.abstractions.grading.AcceptedAnswer
import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.support.OfflineController
import it.evadid.workbook.sync.{UpdateImportance}

import it.evadid.core.datastructures.language.LanguageMapContentId
import munit.FunSuite
import upickle.default.*
import it.evadid.workbook.support.TestExecutionContext
import scala.concurrent.{ExecutionContext, Future}

class AnswerTableInteractionSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private def correctCells(answer: TableAnswer): Future[Int] = Future.traverse(table.gradingElements)(
    _.resultFor(answer, TestExecutionContext())).map(_.count(_.isCorrect))

  private def id(s: String) = LanguageMapContentId(s"test/$s")

  private val one = EditableTableCell.choiceValue(id("one"))
  private val binary = EditableTableCell.choice(List(id("zero"), id("one")), Some(id("one")))
  private val table = AnswerTableInteraction(ElementId("table"), id("caption"), List(id("row1"), id("row2")),
    List(id("col1"), id("col2")), List(
      List(FixedTableCell(id("given")), binary),
      List(EditableTableCell(Some(AcceptedAnswer.spellings("hello", "hi"))), EditableTableCell())))

  test("editable indices skip fixed cells and updates preserve unrelated answers") {
    assertEquals(table.editableIndex(0, 0), None)
    assertEquals(table.editableIndex(0, 1), Some(0))
    assertEquals(table.editableIndex(1, 0), Some(1))
    assertEquals(table.editableIndex(1, 1), Some(2))
    val updated = table.update(table.defaultValue, 1, 0, "hello").map(_.values)
    assertEquals(updated, Right(List("", "hello", "")))
    assertEquals(table.defaultValue.values, List("", "", ""))
    assertEquals(table.update(table.defaultValue, 0, 0, "changed"), Left(TableEditProblem.FixedCell))
    for ((row, col) <- List((-1, 0), (2, 0), (0, -1), (0, 2))) {
      assertEquals(table.editableIndex(row, col), None)
      assertEquals(table.update(table.defaultValue, row, col, "changed"), Left(TableEditProblem.OutsideTable))
    }
  }
  test("choices accept only configured values and may be cleared; free input preserves text") {
    assertEquals(table.update(table.defaultValue, 0, 1, "1"), Left(TableEditProblem.NotAChoice))
    val updated = TableAnswer(List(one, "", ""))
    assertEquals(table.update(table.defaultValue, 0, 1, one), Right(updated))
    assertEquals(table.update(updated, 0, 1, "").map(_.values.head), Right(""))
    val text = " Quotes: \"Grüße\"\n\\ "
    assertEquals(table.update(updated, 1, 1, text).map(_.values.last), Right(text))
  }
  test("grading counts only expected cells and accepts trimmed alternatives case sensitively") {
    assertEquals(table.gradingElements.size, 2)
    Future.traverse(Seq(table.defaultValue, TableAnswer(Seq(one, " hi ", "")), TableAnswer(Seq(one, "hello", "")),
      TableAnswer(Seq(one, "HELLO", "reflection"))))(correctCells).map(counts => assertEquals(counts, Seq(0, 2, 2, 1)))
  }
  test("ungraded tables do not invent correctness") {
    val reflection = table.copy(rows = List(
      List(FixedTableCell(id("given")), EditableTableCell()),
      List(EditableTableCell(), EditableTableCell())))
    assert(reflection.gradingElements.isEmpty)
  }
  test("invalid dimensions, empty tables and invalid cell definitions fail early") {
    intercept[IllegalArgumentException](table.copy(rowLabels = Nil))
    intercept[IllegalArgumentException](table.copy(columnLabels = Nil))
    intercept[IllegalArgumentException](table.copy(rows = table.rows.take(1)))
    intercept[IllegalArgumentException](table.copy(rows = List(List(binary), List(binary))))
    intercept[IllegalArgumentException](table.copy(rows = List.fill(2)(List.fill(2)(FixedTableCell(id("given"))))))
    intercept[IllegalArgumentException](EditableTableCell(choices = List(id("one"), id("one"))))
    for (expected <- List(Nil, List(" "), List("1")))
      intercept[IllegalArgumentException](EditableTableCell(Some(AcceptedAnswer.spellings(expected*)), List(id("zero"), id("one"))))
  }
  test("wrong stored dimensions cannot be updated, saved or restored") {
    val invalid = TableAnswer(List("1"))
    assertEquals(table.update(invalid, 0, 1, "1"), Left(TableEditProblem.DimensionMismatch))
    intercept[IllegalArgumentException](table.validateState(invalid))
    intercept[IllegalArgumentException](table.validateState(table.interactionFormat.stateSerializer.deserialize(write(invalid))))
  }
  test("learner values round-trip without changing whitespace or special characters") {
    val answer = TableAnswer(List(one, " hi ", "Quotes: \"Grüße\"\n\\"))
    assertEquals(table.interactionFormat.stateSerializer.deserialize(table.interactionFormat.stateSerializer.serialize(answer)), answer)
  }

  test("per-cell results are persisted with their registered table graders") {
    val answer = TableAnswer(Seq(one, "hello", "reflection"))
    val answers = OfflineController.of(table)
    answers.setStateFromUserInteraction(table, answer, UpdateImportance.MAJOR)
    val control = answers.feedback(table)
    // Saving starts an automatic grading, which skips the cells; the check runs them once it finished.
    OfflineController.checked(control).map { result =>
      assertEquals(result.testsWithResults.size, 2)
      assert(result.testsWithResults.forall(_.isCorrect))
      val history = answers.currentHistory(table)
      val serializer = table.interactionFormat.historySerializer
      assertEquals(serializer.deserialize(serializer.serialize(history)), history)
    }
  }
}
