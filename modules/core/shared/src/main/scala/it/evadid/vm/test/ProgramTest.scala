package it.evadid.vm.test

import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.vm.conversion.unittest.ProgramForUnitTestExecution
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import upickle.default.*

import scala.concurrent.{ExecutionContext, Future}

/** One unit-test run of a program ([[ProgrammingTestRunner]]): the Python test code `code`, run against the program as
  * written (or, with `sharedProgram`, its shared BeExpression), and what the run observes besides passing or failing.
  * A run is an annotation of the answer ([[it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramTestRunFormat]]),
  * requested by the graders that grade it ([[it.evadid.workbook.abstractions.annotation.AnnotationRequest.RunTest]]).
  */
final case class ProgramTest(code: String, sharedProgram: Boolean = false, observeProgram: Boolean = false,
    observeInvocation: Boolean = false, observeComparison: Boolean = false, collectDrawing: Boolean = false,
    checkDrawingUsesRecursion: Boolean = false, drawingOwner: Option[String] = None) derives ReadWriter {
  /** What a recorded run names its test by: the content of the whole request. */
  lazy val key: String = ContentIdentity.key(writeJs(this))

  /** Runs the test on `state` with the first of `clients` that runs Python. */
  def run(state: ProgrammingState, clients: Seq[ExecutionClient])(using ExecutionContext): Future[ProgrammingTestRunner.Result] =
    Future(if sharedProgram then ProgramForUnitTestExecution.fromSharedExpression(state) else ProgramForUnitTestExecution.fromState(state))
      .flatMap {
        case Right(program) => ProgrammingTestRunner.execute(program, code, clients, observeProgram = observeProgram,
          observeInvocation = observeInvocation, observeComparison = observeComparison, collectDrawing = collectDrawing,
          checkDrawingUsesRecursion = checkDrawingUsesRecursion, drawingOwner = drawingOwner)
        case Left(error) => Future.successful(ProgrammingTestRunner.Result(BeTestResult.Error(error.message)))
      }
}

/** A recorded unit-test run: the test it ran ([[ProgramTest.key]]) and its result, none before it arrived. */
final case class ProgramTestRun(test: String, result: Option[ProgrammingTestRunner.Result]) derives ReadWriter
