package it.evadid.vm.execution.unittest

import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.vm.execution.{ExecutionOutcome, ProgramEntry, RunnableProgram}
import it.evadid.vm.state.ProgrammingState
import upickle.default.*

import scala.concurrent.{ExecutionContext, Future}

/** One unit-test run of a program ([[ProgrammingTestRunner]]): the Python test code `code`, run against the program as
  * written (or, with `sharedProgram`, its shared BeExpression), and what the run observes besides passing or failing.
  * `run_program()` starts the program at `entry` ([[ProgrammingTestRunner.execute]]). A run is an annotation of the answer ([[it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramTestRunFormat]]),
  * requested by the graders that grade it ([[it.evadid.workbook.abstractions.annotation.AnnotationRequest.RunTest]]).
  */
final case class ProgramTest(code: String, sharedProgram: Boolean = false, observeProgram: Boolean = false,
    observeInvocation: Boolean = false, observeComparison: Boolean = false, collectDrawing: Boolean = false,
    checkDrawingUsesRecursion: Boolean = false, drawingOwner: Option[String] = None,
    entry: ProgramEntry = ProgramEntry.start) derives ReadWriter {
  /** What a recorded run names its test by: the content of the whole request. */
  lazy val key: String = ContentIdentity.key(writeJs(this))

  /** Runs the test on `state` with `executor`, which runs it where Python runs. */
  def run(state: ProgrammingState, executor: ExecutionClient)(using ExecutionContext): Future[ProgrammingTestRunner.Result] =
    Future(RunnableProgram.of(state).testModule(sharedProgram))
      .flatMap {
        case Right(program) => ProgrammingTestRunner.execute(program, code, executor, observeProgram = observeProgram,
          observeInvocation = observeInvocation, observeComparison = observeComparison, collectDrawing = collectDrawing,
          checkDrawingUsesRecursion = checkDrawingUsesRecursion, drawingOwner = drawingOwner, entry = entry)
        case Left(error) => Future.successful(ProgrammingTestRunner.Result(
          BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.Unrunnable(error)))))
      }
}

/** A recorded unit-test run: the test it ran ([[ProgramTest.key]]) and its result, none before it arrived. */
final case class ProgramTestRun(test: String, result: Option[ProgrammingTestRunner.Result]) derives ReadWriter
