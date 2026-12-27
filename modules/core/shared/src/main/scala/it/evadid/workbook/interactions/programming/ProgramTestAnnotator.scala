package it.evadid.workbook.interactions.programming

import it.evadid.core.util.error.SerializedException
import it.evadid.vm.execution.unittest.ProgramTestRun
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, WorkbookInteractionAnnotator}
import it.evadid.workbook.abstractions.feedback.FeedbackRun
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramTestRunFormat
import it.evadid.vm.state.ProgrammingState

import scala.concurrent.{ExecutionContext, Future}

/** Runs a unit test on a program ([[it.evadid.vm.execution.unittest.ProgramTest.run]]) and annotates it with the result
  * ([[ProgramTestRunFormat]]), one annotation per test, which runs only when a grader of that test asks for it
  * ([[it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader]]). A run that
  * reached no verdict (its execution failed) fails with the reason, so a forced grading runs it again; a passed or
  * failed test completes.
  */
final case class ProgramTestAnnotator() extends WorkbookInteractionAnnotator[ProgrammingState, ProgramTestRun] {
  val format: AnnotationFormat[ProgrammingState, ProgramTestRun] = ProgramTestRunFormat

  def annotate(state: ProgrammingState, request: AnnotationRequest, execution: ExecutionContextInformation,
      partial: ProgramTestRun => Unit): FeedbackRun[ProgramTestRun] = request match {
    case AnnotationRequest.RunTest(test) =>
      given ExecutionContext = execution.futureExecutionContext

      FeedbackRun(test.run(state, execution.executor).map(result => ProgramTestRun(test.key, Some(result))), () => ())
    case _ => FeedbackRun(Future.failed(SerializedException("A unit-test run needs the test to run")), () => ())
  }
}
