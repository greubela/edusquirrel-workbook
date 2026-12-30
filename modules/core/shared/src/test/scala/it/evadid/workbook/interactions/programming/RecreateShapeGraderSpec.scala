package it.evadid.workbook.interactions.programming

import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget

import it.evadid.workbook.abstractions.ElementId

import it.evadid.vm.state.ProgramFixtures.drawing
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.workbook.support.OfflineController

import it.evadid.core.datastructures.language.AppLanguage.Python

import it.evadid.workbook.abstractions.grading.{GradingImportance, Verdict}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{LineMatching, RecreateShapeGrader, ShapeComparison}
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance.MAJOR
import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.ExecutionContext.Implicits.global
import it.evadid.workbook.support.TestExecutionContext
import it.evadid.vm.conversion.intrinsics.TurtleIntrinsics
import it.evadid.vm.execution.{ProgramEngine, ProgramEntry, ProgramRunRequest, ProgramValue}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{CommandUsageMeasure, TurtleCommandUsageGrader}
import munit.FunSuite

class RecreateShapeGraderSpec extends FunSuite {
  test("the reported Python staircase grades correctly in every supported source representation") {
    val state = ProgrammingState.fromRaw("forward(100)\nturn_right(90)\nforward(100)\nturn_right(270)\nforward(100)", Python, KnownDependencies.libraries)
    val target = TurtleGraphic.TurtleGraphicSvgString("M 0 0 L 100 0 L 100 100 L 200 100")
    val commands = drawing(state)
    assertEquals(commands.size, 5, clues(commands))
    Future.traverse(List(state, state.toSnapStructured, state.toJavaState)) { source =>
      RecreateShapeGrader(ShapeTarget.Drawing(target), GradingImportance.REQUIRED_TEST).resultFor(source, TestExecutionContext()).map { result =>
        assertEquals(result.verdict, Some(Verdict.Correct), clues(source, commands))
      }
    }

  }

  test("a shape test compares the answer's run from its entry with the sample solution's run from the same entry") {
    def python(code: String) = ProgrammingState.fromRaw(code, Python, KnownDependencies.libraries)
    val polygon = "def polygon(corners: int, length: int) -> None:\n    for _ in range(corners):\n        forward(length)\n        left(360 / corners)\n"
    val solution = python(polygon + "polygon(4, 50)\n")
    // The start draws a square in both; only the call shows that the answer's function ignores its corners.
    val squares = python("def polygon(corners: int, length: int) -> None:\n    for _ in range(4):\n        forward(length)\n        left(90)\n" +
      "polygon(4, 50)\n")
    val heptagon = ProgramEntry.call("polygon", ProgramValue.Integer(7), ProgramValue.Integer(40))
    def grade(entry: ProgramEntry, answer: ProgrammingState) =
      RecreateShapeGrader(ShapeTarget.SampleSolution(solution), GradingImportance.REQUIRED_TEST, entry = entry)
        .resultFor(answer, TestExecutionContext()).map(_.verdict)
    for {
      start <- grade(ProgramEntry.start, squares)
      call <- grade(heptagon, squares)
      correct <- grade(heptagon, python(polygon))
    } yield {
      assertEquals((start, correct), (Some(Verdict.Correct), Some(Verdict.Correct)), "a call runs without the program's startup code")
      assert(!call.contains(Verdict.Correct), call)
    }
  }

  test("the starting program uses the exercise's turtle and console output, whatever the source calls") {
    val interaction = ProgrammingExercise.recreateTurtleShape(ElementId("dependencies"), ProgrammingState.fromRaw("x = 1", Python), ShapeTarget.Drawing(TurtleGraphic.TurtleGraphicSvgString("M0 0 L10 0")))
    import it.evadid.vm.conversion.dependencies.KnownDependencies
    assertEquals(interaction.initProgram, interaction.defaultValue)
    assertEquals(interaction.defaultValue.availableDependencies, Set(KnownDependencies.turtle, KnownDependencies.system),
      "one System module covers the output and the error stream")
  }

  test("interaction grading follows its comparison for travel and subdivision") {
    val cases = List(
      ("forward(5)\nforward(5)", "M0 0 L10 0", List(Verdict.Correct, Verdict.Correct, Verdict.Correct)),
      ("forward(10)\npen_up()\ngoto_x_y(10, 5)\ngoto_x_y(20, 0)\npen_down()\nforward(10)", "M0 0 L10 0 M20 0 L30 0",
        List(Verdict.PartiallyCorrect, Verdict.Correct, Verdict.Correct)))
    Future.traverse(cases) { (program, path, grades) =>
      val comparisons = List(ShapeComparison(LineMatching.Exact(travel = true)), ShapeComparison(), ShapeComparison(LineMatching.Covered()))
      Future.traverse(comparisons.zip(grades).zipWithIndex) { case ((policy, expected), index) =>
        val interaction = ProgrammingExercise.recreateTurtleShape(ElementId(s"policy-$index"), ProgrammingState.fromRaw(program, Python, KnownDependencies.libraries), ShapeTarget.Drawing(TurtleGraphic.TurtleGraphicSvgString(path)), comparison = policy)
        // The unedited default answer has no event, so its grading must be requested.
        OfflineController.of(interaction).feedback(interaction).getOrCalculateGrading(forceGrading = true).map { result =>
          assertEquals(result.testsWithResults.head.verdict, Some(expected), clues(policy, program))
        }
      }
    }
  }

  test("a completed earlier draft cannot grade the corrected staircase") {
    val target = TurtleGraphic.TurtleGraphicSvgString("M0 0 L100 0 L100 100 L200 100")
    val first = ProgrammingState.fromRaw("forward(100)\nforward(100)", Python, KnownDependencies.libraries)
    val corrected = ProgrammingState.fromRaw("forward(100)\nturn_right(90)\nforward(100)\nturn_right(270)\nforward(100)", Python, KnownDependencies.libraries)
    val interaction = ProgrammingExercise.recreateTurtleShape(ElementId("edited-staircase"), first, ShapeTarget.Drawing(target))
    val answers = OfflineController.of(interaction)

    // Each edit's automatic grading skips the shape grader; the requested one after it runs it.
    def requested() = OfflineController.checked(answers.feedback(interaction))

    answers.setStateFromUserInteraction(interaction, first, MAJOR)
    requested().flatMap { old =>
      assertEquals(old.testsWithResults.head.verdict, Some(Verdict.PartiallyCorrect))
      answers.setStateFromUserInteraction(interaction, corrected, MAJOR)
      requested().map { current =>
        assertEquals(current.state, corrected)
        assertEquals(current.testsWithResults.head.verdict, Some(Verdict.Correct))
        assertEquals(answers.currentHistory(interaction).gradingForState(interaction.gradingElements, first), old)
      }
    }
  }

  test("an edit grades the shape; its graders share one run") {
    val target = TurtleGraphic.TurtleGraphicSvgString("M0 0 L10 0")
    val limit = TurtleCommandUsageGrader(TurtleIntrinsics.named("forward").get.name, 1, CommandUsageMeasure.CallsDuringExecution, "limit")
    val interaction = ProgrammingExercise.recreateTurtleShape(ElementId("automatic-shape"), ProgrammingState.fromRaw("forward(5)", Python,
      KnownDependencies.libraries), ShapeTarget.Drawing(target), graders = ProgrammingGraders(Seq(limit), None))
    val answers = OfflineController.of(interaction)
    // The graders' runs that start, by Pyodide or else statically; the learner's own run after the edit is another one.
    val started = it.evadid.core.datastructures.state.State(Vector.empty[AnnotationRequest])
    answers.feedback(interaction).runningAnnotations(AnnotationFormat.ProgramRunFormat).get.addObserver(running =>
      started.update(seen => seen ++ running.keys.map(_._2).filter {
        case AnnotationRequest.Run(run) => run.engine == ProgramEngine.PyodideOrStatic
        case _ => false
      }.filterNot(seen.contains)))
    def runs = started.now().size

    val answered = ProgrammingState.fromRaw("forward(10)", Python, KnownDependencies.libraries)
    answers.setStateFromUserInteraction(interaction, answered, MAJOR)

    answers.feedback(interaction).getOrCalculateGrading().map { automatic =>
      val shape = interaction.gradingElements.head
      assertEquals(automatic.graderResultMap(shape).verdict, Some(Verdict.Correct))
      assertEquals(automatic.graderResultMap(limit).verdict, Some(Verdict.Correct))
      assertEquals(runs, 1, "the shape grader and the limit share one run")
    }
  }
}
