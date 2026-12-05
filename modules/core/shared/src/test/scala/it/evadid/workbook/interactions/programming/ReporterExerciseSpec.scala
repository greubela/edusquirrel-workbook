package it.evadid.workbook.interactions.programming

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.workbook.support.OfflineController

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.conversion.snapexpression.SnapCustomBlockRules
import it.evadid.workbook.abstractions.grading.{GradingImportance, GradingStatus}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{RecreateShapeGrader, TurtleGraphic, TurtleRecreateShapeInteraction}
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel.BlockDefinition
import it.evadid.workbook.interactions.programming.state.snap.SnapVocabulary.BlockType
import it.evadid.workbook.sync.UpdateImportance.MAJOR
import it.evadid.workbook.support.TestExecutionContext
import munit.FunSuite
import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.Future

/** A turtle exercise answered with functions that return values: graded alike in every language, and kept
  * through Snap's write-back of an edited Python program.
  */
class ReporterExerciseSpec extends FunSuite {
  private val square = TurtleGraphic.TurtleGraphicProgram(
    ProgrammingState.fromRaw("for _ in range(4):\n    forward(20)\n    left(90)\n", Python, KnownDependencies.libraries).toBeExpression.turtleCommandExecutionInfo.completedCommands)
  private val reporters = "def side(n: float) -> float:\n    return n * 4\n\ndef more(i: float) -> bool:\n    return i < 4\n\n" +
    "i = 0\nwhile more(i):\n    forward(side(5))\n    left(90)\n    i = i + 1\n"
  private val answer = ProgrammingState.fromRaw(reporters, Python, KnownDependencies.libraries)

  private def grade(source: ProgrammingState): Future[GradingStatus] =
    RecreateShapeGrader(square, GradingImportance.REQUIRED_TEST).gradeStateSafe(source, true, MAJOR, TestExecutionContext()).map(_.gradingStatus)

  test("an answer built from reporters and predicates grades correct in Python, Java and Snap") {
    val sources = List[ProgrammingState](answer, answer.toJavaState, answer.toSnapStructured,
      ProgrammingStateConverter.convertToLanguage(answer.toSnapStructured, Python).toOption.get)
    Future.traverse(sources)(source => grade(source).map(source.associatedLanguage -> _)).map { results =>
      assertEquals(results.map(_._2), List.fill(sources.size)(GradingStatus.Correct), results.toString)
    }
  }

  test("a reporter returning the wrong value grades incorrect, also after the Snap round trip") {
    val wrong = ProgrammingState.fromRaw(reporters.replace("n * 4", "n * 3"), Python, KnownDependencies.libraries)
    Future.traverse(List[ProgrammingState](wrong, wrong.toSnapStructured, wrong.toJavaState))(grade).map { results =>
      assert(results.forall(_ != GradingStatus.Correct), results.toString)
    }
  }

  test("the exercise interaction grades a student's reporter answer from its history") {
    val interaction = TurtleRecreateShapeInteraction("reporter-square", ProgrammingState.fromRaw("pass\n", Python, KnownDependencies.libraries), square)
    val answers = OfflineController.of(interaction)
    answers.setStateFromUserInteraction(interaction, answer.toSnapStructured, MAJOR)
    // The edit's automatic grading skips the shape grader; the requested one after it runs it.
    answers.feedback(interaction).getOrCalculateGrading().flatMap(_ =>
      answers.feedback(interaction).getOrCalculateGrading(forceGrading = true)).map { graded =>
      assertEquals(graded.testsWithResults.head.gradingStatus, GradingStatus.Correct)
    }
  }


}
