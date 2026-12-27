package it.evadid.workbook.interactions.programming

import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget

import it.evadid.workbook.abstractions.ElementId

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.workbook.support.OfflineController

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.workbook.abstractions.grading.{GradingImportance, Verdict}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.*
import it.evadid.vm.state.ProgramFixtures.{drawing, python}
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
    drawing(python("for _ in range(4):\n    forward(20)\n    left(90)\n")))
  private val reporters = "def side(n: float) -> float:\n    return n * 4\n\ndef more(i: float) -> bool:\n    return i < 4\n\n" +
    "i = 0\nwhile more(i):\n    forward(side(5))\n    left(90)\n    i = i + 1\n"
  private val answer = ProgrammingState.fromRaw(reporters, Python, KnownDependencies.libraries)

  private def grade(source: ProgrammingState): Future[Verdict] =
    RecreateShapeGrader(ShapeTarget.Drawing(square), GradingImportance.REQUIRED_TEST).resultFor(source, TestExecutionContext()).map(_.verdict.get)

  test("an answer built from reporters and predicates grades correct in Python, Java and Snap") {
    val sources = List[ProgrammingState](answer, answer.toJavaState, answer.toSnapStructured,
      ProgrammingStateConverter.convertToLanguage(answer.toSnapStructured, Python).toOption.get)
    Future.traverse(sources)(source => grade(source).map(source.associatedLanguage -> _)).map { results =>
      assertEquals(results.map(_._2), List.fill(sources.size)(Verdict.Correct), results.toString)
    }
  }

  test("a reporter returning the wrong value grades incorrect, also after the Snap round trip") {
    val wrong = ProgrammingState.fromRaw(reporters.replace("n * 4", "n * 3"), Python, KnownDependencies.libraries)
    Future.traverse(List[ProgrammingState](wrong, wrong.toSnapStructured, wrong.toJavaState))(grade).map { results =>
      assert(results.forall(_ != Verdict.Correct), results.toString)
    }
  }

  test("the exercise interaction grades a student's reporter answer from its history") {
    val interaction = ProgrammingExercise.recreateTurtleShape(ElementId("reporter-square"), ProgrammingState.fromRaw("pass\n", Python, KnownDependencies.libraries), ShapeTarget.Drawing(square))
    val answers = OfflineController.of(interaction)
    answers.setStateFromUserInteraction(interaction, answer.toSnapStructured, MAJOR)
    // The edit's automatic grading skips the shape grader; the requested one after it runs it.
    answers.feedback(interaction).getOrCalculateGrading().flatMap(_ =>
      answers.feedback(interaction).getOrCalculateGrading(forceGrading = true)).map { graded =>
      assertEquals(graded.testsWithResults.head.verdict, Some(Verdict.Correct))
    }
  }

}
