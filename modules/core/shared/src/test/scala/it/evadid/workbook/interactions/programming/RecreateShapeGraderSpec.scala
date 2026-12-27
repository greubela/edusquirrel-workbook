package it.evadid.workbook.interactions.programming

import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget

import it.evadid.workbook.abstractions.ElementId

import it.evadid.vm.state.ProgramFixtures.drawing
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.workbook.support.OfflineController

import it.evadid.core.datastructures.language.AppLanguage.Python

import it.evadid.workbook.abstractions.grading.{GradingImportance, Verdict}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{RecreateShapeGrader, TurtleDrawingPolicy}
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance.MAJOR
import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.ExecutionContext.Implicits.global
import it.evadid.workbook.support.TestExecutionContext
import it.evadid.vm.conversion.intrinsics.TurtleIntrinsics
import it.evadid.vm.execution.{ProgramEngine, ProgramRunRecord, ProgramRunRequest}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest}
import it.evadid.workbook.history.events.FeedbackEndedEvent
import it.evadid.workbook.abstractions.feedback.FeedbackSource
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

  test("the starting program uses the exercise's turtle and console output, whatever the source calls") {
    val interaction = ProgrammingExercise.recreateTurtleShape(ElementId("dependencies"), ProgrammingState.fromRaw("x = 1", Python), ShapeTarget.Drawing(TurtleGraphic.TurtleGraphicSvgString("M0 0 L10 0")))
    import it.evadid.vm.conversion.dependencies.KnownDependencies
    assertEquals(interaction.initProgram, interaction.defaultValue)
    assertEquals(interaction.defaultValue.availableDependencies, Set(KnownDependencies.turtle, KnownDependencies.system),
      "one System module covers the output and the error stream")
  }

  test("interaction grading follows its drawing policy for travel and subdivision") {
    val cases = List(
      ("forward(5)\nforward(5)", "M0 0 L10 0", List(Verdict.Correct, Verdict.Correct, Verdict.Correct)),
      ("forward(10)\npen_up()\ngoto_x_y(10, 5)\ngoto_x_y(20, 0)\npen_down()\nforward(10)", "M0 0 L10 0 M20 0 L30 0",
        List(Verdict.PartiallyCorrect, Verdict.Correct, Verdict.Correct)))
    Future.traverse(cases) { (program, path, grades) =>
      Future.traverse(TurtleDrawingPolicy.values.toList.zip(grades)) { (policy, expected) =>
        val interaction = ProgrammingExercise.recreateTurtleShape(ElementId(s"policy-$policy"), ProgrammingState.fromRaw(program, Python, KnownDependencies.libraries), ShapeTarget.Drawing(TurtleGraphic.TurtleGraphicSvgString(path)), comparisonPolicy = policy)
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
    def requested() = answers.feedback(interaction).getOrCalculateGrading()
      .flatMap(_ => answers.feedback(interaction).getOrCalculateGrading(forceGrading = true))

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

  test("an edit grades the shape, reading the run the exercise recorded for it") {
    val target = TurtleGraphic.TurtleGraphicSvgString("M0 0 L10 0")
    val limit = TurtleCommandUsageGrader(TurtleIntrinsics.named("forward").get.name, 1, CommandUsageMeasure.CallsDuringExecution, "limit")
    val interaction = ProgrammingExercise.recreateTurtleShape(ElementId("automatic-shape"), ProgrammingState.fromRaw("forward(5)", Python,
      KnownDependencies.libraries), ShapeTarget.Drawing(target), graders = ProgrammingGraders(Seq(limit), None))
    val answers = OfflineController.of(interaction)
    val answered = ProgrammingState.fromRaw("forward(10)", Python, KnownDependencies.libraries)
    answers.setStateFromUserInteraction(interaction, answered, MAJOR)

    // The graders' runs, by Pyodide or else statically; the learner's own run after the edit is another one.
    def runs = answers.currentHistory(interaction).sourcedEvents.count {
      case event: FeedbackEndedEvent[?] => event.source == FeedbackSource.Annotation(AnnotationFormat.ProgramRunFormat) &&
        event.record.outcome.arrived.exists { case run: ProgramRunRecord => run.request.engine == ProgramEngine.PyodideOrStatic; case _ => false }
      case _ => false
    }

    answers.feedback(interaction).getOrCalculateGrading().map { automatic =>
      val shape = interaction.gradingElements.head
      assertEquals(automatic.graderResultMap(shape).verdict, Some(Verdict.Correct))
      assertEquals(automatic.graderResultMap(limit).verdict, Some(Verdict.Correct))
      assertEquals(runs, 1, "the shape grader and the limit share one recorded run")
    }
  }
}
