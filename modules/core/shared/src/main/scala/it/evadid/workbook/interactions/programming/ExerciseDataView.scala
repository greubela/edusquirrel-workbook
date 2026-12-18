package it.evadid.workbook.interactions.programming

import it.evadid.vm.simulation.{ProgramEntry, ProgramRunConfig}
import it.evadid.vm.simulation.data.ProgramArgument
import upickle.default.*
import upickle.implicits.key

/** The list one call changes, which the editor shows afterwards: the program's `function` called with `arguments`, its
  * first list argument shown as a list or as a sudoku of 81 cells.
  */
enum ExerciseDataView derives ReadWriter {
  @key("NumberList") case NumberList(function: String, arguments: Seq[ProgramArgument])
  @key("Sudoku") case Sudoku(function: String, arguments: Seq[ProgramArgument])

  def call: ProgramEntry.Call = this match {
    case NumberList(function, arguments) => ProgramEntry.Call(function, arguments)
    case Sudoku(function, arguments) => ProgramEntry.Call(function, arguments)
  }

  /** The static run of [[call]] that previews show. */
  def run: ProgramRunConfig = ProgramRunConfig(call)
}
