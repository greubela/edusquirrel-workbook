package it.evadid.workbook.interactions.programming

import it.evadid.vm.BeProgram
import it.evadid.vm.execution.{ProgramEntry, RunnableProgram}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import upickle.default.{ReadWriter, readwriter}

import it.evadid.workbook.abstractions.*

/** A test of a programming exercise's answer, named by `testId`. */
trait ProgrammingTestGrader extends WorkbookInteractionGrader[ProgrammingState, AdditionalProgrammingTestInfo] {
  def testId: String

  /** Where the program starts for this test: its main method or a call of one of its functions with fixed arguments.
    * A test that runs the program judges the run from here (a unit test's `run_program()` starts here); a test of the
    * code as written judges the code a run from here reaches ([[reach]]).
    */
  def entry: ProgramEntry

  /** The code a run of `state` from [[entry]] reaches ([[RunnableProgram.reach]]); fails for a program that cannot be
    * read, whose code cannot be checked.
    */
  protected def reach(state: ProgrammingState): BeProgram.Reach =
    RunnableProgram.of(state, entry).reach.fold(reason => throw IllegalArgumentException(s"The program's code cannot be checked: $reason"), identity)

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
