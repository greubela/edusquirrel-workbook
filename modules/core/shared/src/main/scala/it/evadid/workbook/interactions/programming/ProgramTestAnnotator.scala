package it.evadid.workbook.interactions.programming

import it.evadid.distribution.command.SerializedException
import it.evadid.vm.test.{BeTestResult, ProgramTestRun}
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, AnnotationRun, WorkbookInteractionAnnotator}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramTestRunFormat
import it.evadid.workbook.interactions.programming.state.ProgrammingState

import scala.concurrent.{ExecutionContext, Future}

/** Runs a unit test on a program ([[it.evadid.vm.test.ProgramTest.run]]) and annotates it with the result
  * ([[ProgramTestRunFormat]]), one annotation per test, which runs only when a grader of that test asks for it
  * ([[it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader]]). A run that
  * could not produce a result (the runner reports an error) fails with its reason, so a forced grading runs it again;
  * a passed or failed test completes.
  */
final case class ProgramTestAnnotator() extends WorkbookInteractionAnnotator[ProgrammingState, ProgramTestRun] {
  val format: AnnotationFormat[ProgrammingState, ProgramTestRun] = ProgramTestRunFormat

  def annotate(state: ProgrammingState, request: AnnotationRequest, execution: ExecutionContextInformation,
      partial: ProgramTestRun => Unit): AnnotationRun[ProgramTestRun] = request match {
    case AnnotationRequest.RunTest(test) =>
      given ExecutionContext = execution.futureExecutionContext

      AnnotationRun(test.run(state, execution.availableExecutionClients).flatMap { result =>
        result.result match {
          case BeTestResult.Error(message) => Future.failed(SerializedException(message))
          case _ => Future.successful(ProgramTestRun(test.key, Some(result)))
        }
      }, () => ())
    case _ => AnnotationRun(Future.failed(SerializedException("A unit-test run needs the test to run")), () => ())
  }
}
