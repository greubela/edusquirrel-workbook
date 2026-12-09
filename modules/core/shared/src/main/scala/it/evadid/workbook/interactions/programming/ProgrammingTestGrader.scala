package it.evadid.workbook.interactions.programming

import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import upickle.default.{ReadWriter, readwriter}

import it.evadid.workbook.abstractions.*
import it.evadid.workbook.abstractions.InteractionFormat.*
trait ProgrammingTestGrader extends WorkbookInteractionGrader[ProgrammingState, AdditionalProgrammingTestInfo] {
  def testId: String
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
