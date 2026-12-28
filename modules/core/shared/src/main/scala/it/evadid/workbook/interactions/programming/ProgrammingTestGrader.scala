package it.evadid.workbook.interactions.programming

import it.evadid.vm.execution.ProgramEntry
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import upickle.default.{ReadWriter, readwriter}

import it.evadid.workbook.abstractions.*

/** A test of a programming exercise's answer, named by `testId`. */
trait ProgrammingTestGrader extends WorkbookInteractionGrader[ProgrammingState, AdditionalProgrammingTestInfo] {
  def testId: String

  /** Where the program starts for this test: its main method or a call of one of its functions with fixed arguments.
    * A test that runs the program judges the run from here (a unit test's `run_program()` starts here); a test of the
    * code as written carries it as the program's entry, which its verdict does not depend on.
    */
  def entry: ProgramEntry

  def publishProgramObservation: Boolean = false
}

object ProgrammingTestGrader {
  given ReadWriter[ProgrammingTestGrader] =
    readwriter[WorkbookInteractionGrader[ProgrammingState, AdditionalProgrammingTestInfo]].bimap(
      grader => grader,
      {
        case grader: ProgrammingTestGrader => grader
        case _ => throw IllegalArgumentException("This grader is not a programming test.")
      })
}
