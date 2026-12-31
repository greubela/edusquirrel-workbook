package it.evadid.workbook.content

import it.evadid.vm.execution.unittest.CPythonRuntime
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader

import scala.concurrent.{ExecutionContext, Future}

/** The verdicts of a staged exercise's unit tests on an answer, run in a local CPython as Pyodide runs them. */
object UnitTestVerdicts {
  /** Each unit test's verdict on `state`, by its id. */
  def of(exercise: ProgrammingExercise, state: ProgrammingState)(using ExecutionContext): Future[Map[String, Verdict]] =
    Future.traverse(exercise.graders.availableGraders.collect { case grader: ProgrammingUnitTestGrader => grader })(grader =>
      grader.gradeState(state, CPythonRuntime.client).map(grader.testId -> _.verdict)).map(_.toMap)
}
