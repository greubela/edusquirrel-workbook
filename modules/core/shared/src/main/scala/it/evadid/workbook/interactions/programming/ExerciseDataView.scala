package it.evadid.workbook.interactions.programming

import it.evadid.vm.execution.{FunctionReference, ProgramEntry, ProgramRunRequest, ProgramValue}
import upickle.default.*
import upickle.implicits.key

/** The list one call changes, which the editor shows afterwards: the program's `function` called with `arguments`, its
  * first list argument shown as a list or as a sudoku of 81 cells.
  */
enum ExerciseDataView derives ReadWriter {
  @key("NumberList") case NumberList(function: String, arguments: Seq[ProgramValue])
  @key("Sudoku") case Sudoku(function: String, arguments: Seq[ProgramValue])

  def call: ProgramEntry.Call = this match {
    case NumberList(function, arguments) => ProgramEntry.Call(FunctionReference(function), arguments)
    case Sudoku(function, arguments) => ProgramEntry.Call(FunctionReference(function), arguments)
  }

  /** The values of the call's first number-list argument: the list the call changes. */
  def startingList: Option[Seq[Int]] = (this match {
    case NumberList(_, arguments) => arguments
    case Sudoku(_, arguments) => arguments
  }).collectFirst { case ProgramValue.NumberList(values) => values }

  /** The static run of [[call]] that previews show. */
  def run: ProgramRunRequest = ProgramRunRequest(call)
}
