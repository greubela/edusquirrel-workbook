package it.evadid.workbook.content

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.ProgrammingState

/** The turtle programs the workbooks hold as Python code: start programs, sample solutions and examples to read. */
object TurtlePrograms {
  /** `code`, which calls the turtle commands by their names, with the import they need outside the workbook too. */
  def withImport(code: String): String = "from turtle import *\n\n" + code

  /** `code` as a Python program with its import ([[withImport]]). */
  def python(code: String): ProgrammingState = ProgrammingState.fromRaw(withImport(code), Python, Set(KnownDependencies.turtle))
}
