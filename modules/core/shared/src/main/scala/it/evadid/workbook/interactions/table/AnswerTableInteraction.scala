package it.evadid.workbook.interactions.table

import it.evadid.core.datastructures.number.NumberMode
import it.evadid.core.util.error.SerializedException

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import it.evadid.workbook.abstractions.grading.{AcceptedAnswer, AcceptedAnswers}
import it.evadid.workbook.abstractions.scaffolding.HintCardScaffolder
import it.evadid.workbook.abstractions.InteractionFormat.AnswerTableInteractionFormat
import upickle.default.*
import scala.util.chaining.*
import upickle.implicits.key

sealed trait AnswerTableCell derives ReadWriter

@key("FixedTableCell")
case class FixedTableCell(content: LanguageMapContentId) extends AnswerTableCell derives ReadWriter

/** A cell the learner fills in: typed in, or chosen among `choices`. A choice is shown as its translated text and stored
  * and graded as its id ([[EditableTableCell.choiceValue]]), so that an answer stays the same in every language; the
  * `expected` values of a cell with choices are such ids ([[EditableTableCell.choice]]).
  */
@key("EditableTableCell")
case class EditableTableCell(expected: Option[Seq[AcceptedAnswer]] = None, choices: Seq[LanguageMapContentId] = Nil)
  extends AnswerTableCell derives ReadWriter {
  require(choices.distinct == choices, "Choices must be distinct")
  require(expected.forall(xs => xs.nonEmpty && xs.forall(answer => answer.isGiven && (answer match {
    case AcceptedAnswer.Spelling(text) => choices.isEmpty || choiceValues.contains(text.trim)
    case _: AcceptedAnswer.Number => choices.isEmpty
  }))), "Expected answers must be nonempty and belong to the choices")

  /** The values the learner can choose, as stored. */
  def choiceValues: Seq[String] = choices.map(EditableTableCell.choiceValue)

}

object EditableTableCell {

  /** How a cell reads a number written into it. */
  val numberMode: NumberMode = NumberMode.Decimal

  /** How an answer stores `choice`. */
  def choiceValue(choice: LanguageMapContentId): String = choice.fullId

  /** A cell offering `choices`, of which `expected` is the right one when given. */
  def choice(choices: Seq[LanguageMapContentId], expected: Option[LanguageMapContentId] = None): EditableTableCell =
    EditableTableCell(expected.map(right => List(AcceptedAnswer.Spelling(choiceValue(right)))), choices)

  /** A choice between `yes` and `no` (e.g. a tick box: ticked or not), right where `expected` is given. */
  def binary(yes: LanguageMapContentId, no: LanguageMapContentId, expected: Option[Boolean] = None): EditableTableCell =
    choice(List(yes, no), expected.map(if _ then yes else no))

}

case class TableAnswer(values: Seq[String]) derives ReadWriter

/** Why a value cannot be written into a cell of an answer table. */
enum TableEditProblem {
  /** The cell is not in the table. */
  case OutsideTable
  /** The cell is fixed: the learner cannot overwrite it. */
  case FixedCell
  /** The cell offers choices, and the value is none of them. */
  case NotAChoice
  /** The answer does not have one value per editable cell of the table. */
  case DimensionMismatch
}

/** Learner values contain only editable cells, in row-major order. Fixed cells cannot be overwritten.
  * `rowHeader` labels the column of row labels; without it that header cell stays empty. `hintCards` are the
  * author's hints, shown one after another ([[HintCardScaffolder]]). */
case class AnswerTableInteraction(elementId: ElementId, caption: LanguageMapContentId,
    rowLabels: Seq[LanguageMapContentId], columnLabels: Seq[LanguageMapContentId], rows: Seq[Seq[AnswerTableCell]],
    rowHeader: Option[LanguageMapContentId] = None, hintCards: Seq[LanguageMapContentId] = Nil)
  extends WorkbookInteractionElement[AnswerTableInteractionFormat.type] {

  require(rowLabels.nonEmpty && columnLabels.nonEmpty && rows.size == rowLabels.size && rows.forall(_.size == columnLabels.size),
    "Table labels and rectangular cells must have matching dimensions")
  val editableCells: Seq[EditableTableCell] = rows.flatten.collect { case c: EditableTableCell => c }
  override val gradingElements = editableCells.zipWithIndex.flatMap((cell, index) => cell.expected.map(TableCellGrader(index, _)))
  override val scaffoldingElements = Option.when(hintCards.nonEmpty)(HintCardScaffolder[TableAnswer, Unit, Unit](hintCards)).toSeq
  require(editableCells.nonEmpty, "An answer table requires an editable cell")
  override lazy val childrenOfThisElement = Nil
  override val defaultValue = TableAnswer(List.fill(editableCells.size)(""))

  override def validateState(value: TableAnswer): Unit = {
    checked(value);
    ()
  }

  private def checked(answer: TableAnswer): TableAnswer = {
    require(answer.values.size == editableCells.size, "Stored table dimensions do not match the exercise")
    answer
  }

  override val associatedFactory = AnswerTableInteraction.factory

  /** The index among the editable cells of the cell at `row` and `column`; none for a fixed cell or one outside the
    * table. */
  def editableIndex(row: Int, column: Int): Option[Int] =
    rows.lift(row).flatMap(_.lift(column)).collect { case _: EditableTableCell =>
      rows.flatten.take(row * columnLabels.size + column).count(_.isInstanceOf[EditableTableCell])
    }

  /** `answer` with `value` in the cell at `row` and `column`, or why it cannot be written there. */
  def update(answer: TableAnswer, row: Int, column: Int, value: String): Either[TableEditProblem, TableAnswer] = for {
    _ <- Either.cond(answer.values.size == editableCells.size, (), TableEditProblem.DimensionMismatch)
    _ <- rows.lift(row).flatMap(_.lift(column)).toRight(TableEditProblem.OutsideTable)
    index <- editableIndex(row, column).toRight(TableEditProblem.FixedCell)
    choices = editableCells(index).choiceValues
    _ <- Either.cond(choices.isEmpty || value.isEmpty || choices.contains(value), (), TableEditProblem.NotAChoice)
  } yield TableAnswer(answer.values.updated(index, value))

  /** Indices of the filled editable cells whose value is not accepted. */
  override def wrongParts(answer: TableAnswer): Set[Int] =
    editableCells.zip(answer.values).zipWithIndex.collect { case ((cell, value), index)
      if value.trim.nonEmpty && cell.expected.exists(expected => !AcceptedAnswers.accepts(expected, value, EditableTableCell.numberMode)) => index
    }.toSet

}

object AnswerTableInteraction {

  /** A table whose every cell the learner fills in, without expected answers; without `rowHeader`, the row labels'
    * column has the default heading.
    */
  def editable(elementId: ElementId, caption: LanguageMapContentId, rows: Seq[LanguageMapContentId], columns: Seq[LanguageMapContentId],
      rowHeader: Option[LanguageMapContentId] = None): AnswerTableInteraction =
    AnswerTableInteraction(elementId, caption, rows, columns, rows.map(_ => columns.map(_ => EditableTableCell())), rowHeader)

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[AnswerTableInteraction] {
    override protected val constructorFieldOrder = List("elementId", "caption", "rowLabels", "columnLabels", "rows", "rowHeader", "hintCards")

    override def finishSerialization(base: WorkbookElementSerializable, e: AnswerTableInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("caption", e.caption).withElementAddedAs("rowLabels", e.rowLabels)
        .withElementAddedAs("columnLabels", e.columnLabels).withElementAddedAs("rows", e.rows)
        .pipe(withRows => e.rowHeader.fold(withRows)(_ => withRows.withElementAddedAs("rowHeader", e.rowHeader)))
        .pipe(withHeader => if e.hintCards.isEmpty then withHeader else withHeader.withElementAddedAs("hintCards", e.hintCards))

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, AnswerTableInteraction] =
      for {
        caption <- e.getElementAs[LanguageMapContentId]("caption")
        rowLabels <- e.getElementAs[Seq[LanguageMapContentId]]("rowLabels")
        columnLabels <- e.getElementAs[Seq[LanguageMapContentId]]("columnLabels")
        rows <- e.getElementAs[Seq[Seq[AnswerTableCell]]]("rows")
        rowHeader <- e.getOptionalElementAs[Option[LanguageMapContentId]]("rowHeader", None)
        hintCards <- e.getOptionalElementAs[Seq[LanguageMapContentId]]("hintCards", Nil)
      } yield AnswerTableInteraction(e.elementId, caption, rowLabels, columnLabels, rows, rowHeader, hintCards)
  }
}
