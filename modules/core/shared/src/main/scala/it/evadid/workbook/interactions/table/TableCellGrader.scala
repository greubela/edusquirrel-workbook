package it.evadid.workbook.interactions.table

import it.evadid.core.datastructures.number.NumberMode
import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.abstractions.ExecutionContextInformation
import scala.concurrent.Future
import upickle.default.ReadWriter

/** Checks one editable cell on request against its accepted answers `expected`. */
case class TableCellGrader(index: Int, expected: Seq[AcceptedAnswer]) extends WorkbookInteractionGrader[TableAnswer, Unit] derives ReadWriter {
  def persistedName: String = TableCellGrader.codec.persistedName

  override protected def identityContent: ujson.Value = AcceptedAnswer.withSpellingsAsTexts(super.identityContent)

  require(index >= 0 && expected.nonEmpty, "A table grader needs a cell and accepted answers")
  override val importance = GradingImportance.REQUIRED_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: TableAnswer, context: ExecutionContextInformation) = Future {
    require(state.values.indices.contains(index), "Stored table dimensions do not match the exercise")
    Assessment(if AcceptedAnswers.accepts(expected, state.values(index), NumberMode.Decimal) then Verdict.Correct else Verdict.Incorrect)
  }(using context.futureExecutionContext)
}

object TableCellGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[TableCellGrader] = WorkbookInteractionGrader.codec("TableCellGrader")
}
