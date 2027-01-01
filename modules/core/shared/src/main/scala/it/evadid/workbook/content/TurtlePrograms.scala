package it.evadid.workbook.content

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.ProgrammingState

/** The turtle programs the workbooks hold as Python code: start programs, sample solutions and examples to read. */
object TurtlePrograms {
  /** `code` as a Python program that calls the turtle commands by their names, with the import they need outside the
    * workbook too.
    */
  def python(code: String): ProgrammingState =
    ProgrammingState.fromRaw("from turtle import *\n\n" + code, Python, Set(KnownDependencies.turtle))
}
