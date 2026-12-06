package it.evadid.workbook.interactions.programming

import upickle.default.*

/** The list one call changes, which the editor shows afterwards: the program's `function` called with `arguments`, its
  * first list argument shown as a list or as a sudoku of 81 cells.
  */
enum ExerciseDataView derives ReadWriter {
  @upickle.implicits.key("NumberList") case NumberList(function: String, arguments: Seq[it.evadid.vm.simulation.data.ProgramArgument])
  @upickle.implicits.key("Sudoku") case Sudoku(function: String, arguments: Seq[it.evadid.vm.simulation.data.ProgramArgument])

  def call: it.evadid.vm.simulation.ProgramEntry.Call = this match {
    case NumberList(function, arguments) => it.evadid.vm.simulation.ProgramEntry.Call(function, arguments)
    case Sudoku(function, arguments) => it.evadid.vm.simulation.ProgramEntry.Call(function, arguments)
  }
}
