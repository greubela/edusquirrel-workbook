package it.evadid.workbook.interactions.programming

import it.evadid.vm.code.defining.BeCallableReference

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.vm.conversion.intrinsics.TurtleIntrinsics
import it.evadid.workbook.sync.UpdateImportance

import it.evadid.core.datastructures.language.WorkbookContent

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.core.datastructures.language.AppLanguage.{English, Danish}
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.*
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.workbook.serialization.WorkbookElementFactory
import it.evadid.workbook.support.TestExecutionContext
import scala.concurrent.Future
import scala.concurrent.ExecutionContext.Implicits.global
import upickle.default.*
import munit.FunSuite

class TurtleCommandUsageGraderSpec extends FunSuite {
  private def grader(command: String, maximum: Int, measure: CommandUsageMeasure): TurtleCommandUsageGrader =
    TurtleCommandUsageGrader(TurtleIntrinsics.named(command).get.name, maximum, measure, s"limit-$command-$measure")
  private def unforced(testGrader: ProgrammingTestGrader, state: ProgrammingState): Future[GradingResult[ProgrammingState, AdditionalProgrammingTestInfo]] =
    testGrader.gradeStateSafe(state, false, UpdateImportance.MAJOR, TestExecutionContext())
  private val loop = ProgrammingState.fromRaw("for i in range(4):\n    forward(10)", Python, KnownDependencies.libraries)
  private val target = TurtleGraphic(List.fill(4)(TurtleCommand.Forward(10.0)))
  private def exercise(limits: MaxCommandUsage): ProgrammingExercise =
    ProgrammingExercise.recreateTurtleShape("limited-shape", loop, target, editorConfig = ProgrammingEditorConfig.beginnerTurtle.copy(maxCommandUsage = limits))

  test("each map entry gets its own required grader, independently of the shape and other limits") {
    val limits = MaxCommandUsage(occurrencesInCode = Map(BeCallableReference.turtle("forward") -> 1, BeCallableReference.turtle("right") -> 0),
      callsDuringExecution = Map(BeCallableReference.turtle("forward") -> 3))
    val interaction = exercise(limits)
    val constraints = interaction.gradingElements.collect { case g: TurtleCommandUsageGrader => g }
    assertEquals(interaction.gradingElements.count(_.isInstanceOf[RecreateShapeGrader]), 1)
    assertEquals(constraints.size, 3)
    assertEquals(constraints.map(_.key).distinct.size, 3)
    assert(constraints.forall(_.importance == GradingImportance.REQUIRED_TEST))
    Future.traverse(interaction.gradingElements)(_.gradeStateSafe(loop, true, UpdateImportance.MAJOR, TestExecutionContext())).map { results =>
      assertEquals(results.head.gradingStatus, GradingStatus.Correct)
      assertEquals(results.slice(1, 4).map(_.gradingStatus), List(GradingStatus.Correct, GradingStatus.Correct, GradingStatus.Incorrect))
    }
  }

  test("source and execution limits include the boundary and work across Python, Snap and Java fragments") {
    val cases = List(
      (CommandUsageMeasure.OccurrencesInCode, 1, GradingStatus.Correct),
      (CommandUsageMeasure.OccurrencesInCode, 0, GradingStatus.Incorrect),
      (CommandUsageMeasure.CallsDuringExecution, 4, GradingStatus.Correct),
      (CommandUsageMeasure.CallsDuringExecution, 3, GradingStatus.Incorrect))
    Future.traverse(List(loop, loop.toSnapStructured, loop.toJavaState)) { state =>
      Future.traverse(cases) { (measure, maximum, expected) =>
        unforced(grader("fd", maximum, measure), state).map { result =>
          assertEquals(result.gradingStatus, expected, clues(state, measure))
          val feedback = result.feedbackInformation.collect { case WorkbookContent.LanguageMapBasedContent(map) => map }.get
          assert(feedback.contentIn(English).map(_.asString).exists(_.contains(maximum.toString)))
          assert(feedback.contentIn(Danish).map(_.asString).exists(_.nonEmpty))
        }
      }
    }
  }

  test("checked Java helper calls are counted once in source and repeatedly during execution") {
    val java = ProgrammingState.fromRaw("""class Drawing {
      static void step() { Turtle.forward(10); }
      public static void main(String[] args) {
        for (int i = 0; i < 4; i++) { step(); }
      }
    }""", Java, KnownDependencies.libraries)
    for {
      source <- unforced(grader("forward", 1, CommandUsageMeasure.OccurrencesInCode), java)
      runtime <- unforced(grader("forward", 3, CommandUsageMeasure.CallsDuringExecution), java)
    } yield {
      assertEquals(source.gradingStatus, GradingStatus.Correct)
      assertEquals(runtime.gradingStatus, GradingStatus.Incorrect)
    }
  }

  test("aliases share counts while absent commands remain unlimited") {
    val state = ProgrammingState.fromRaw("fd(10)\nforward(20)\nrt(90)\nturn_right(90)\nright(90)", Python, KnownDependencies.libraries)
    val constraints = exercise(MaxCommandUsage(callsDuringExecution = Map(BeCallableReference.turtle("forward") -> 2))).gradingElements
      .collect { case g: TurtleCommandUsageGrader => g }
    assertEquals(constraints.size, 1)
    for {
      allowed <- unforced(constraints.head, state)
      rotation <- unforced(grader("turn", 2, CommandUsageMeasure.CallsDuringExecution), state)
    } yield {
      assertEquals(allowed.gradingStatus, GradingStatus.Correct)
      assertEquals(rotation.gradingStatus, GradingStatus.Incorrect)
      assertEquals(exercise(MaxCommandUsage()).gradingElements.size, 2)
    }
  }

  test("unused definitions and untaken branches count in source but not as executed calls") {
    val state = ProgrammingState.fromRaw("def unused():\n    forward(1)\nif False:\n    fd(2)", Python, KnownDependencies.libraries)
    for {
      source <- unforced(grader("forward", 1, CommandUsageMeasure.OccurrencesInCode), state)
      runtime <- unforced(grader("forward", 0, CommandUsageMeasure.CallsDuringExecution), state)
    } yield {
      assertEquals(source.gradingStatus, GradingStatus.Incorrect)
      assertEquals(runtime.gradingStatus, GradingStatus.Correct)
    }
  }

  test("partial execution and malformed programs never produce a successful execution-limit result") {
    val infinite = ProgrammingState.fromRaw("while True:\n    pass", Python, KnownDependencies.libraries)
    for {
      source <- unforced(grader("forward", 0, CommandUsageMeasure.OccurrencesInCode), infinite)
      runtime <- unforced(grader("forward", 0, CommandUsageMeasure.CallsDuringExecution), infinite)
      invalid <- unforced(grader("forward", 0, CommandUsageMeasure.OccurrencesInCode), ProgrammingState.fromRaw("forward(", Python, KnownDependencies.libraries))
    } yield {
      assertEquals(source.gradingStatus, GradingStatus.Correct)
      assert(runtime.gradingStatus.isError)
      assert(invalid.gradingStatus.isError)
    }
  }

  test("user-defined command names do not hide explicitly bound turtle methods") {
    val userOnly = ProgrammingState.fromRaw("def forward(n):\n    pass\nforward(1)", Python, KnownDependencies.libraries)
    val withNativeCall = ProgrammingState.fromRaw(userOnly.toPythonCode + "\nturtle.forward(2)", Python, KnownDependencies.libraries)
    val saved = ProgrammingState.serializer.deserialize(ProgrammingState.serializer.serialize(withNativeCall.toBeExpression))
    Future.traverse(CommandUsageMeasure.values.toList) { measure =>
      Future.traverse(List(withNativeCall, saved)) { state =>
        for {
          user <- unforced(grader("forward", 0, measure), userOnly)
          forbidden <- unforced(grader("forward", 0, measure), state)
          one <- unforced(grader("forward", 1, measure), state)
        } yield {
          assertEquals(user.gradingStatus, GradingStatus.Correct)
          assertEquals(forbidden.gradingStatus, GradingStatus.Incorrect, clues(measure))
          assertEquals(one.gradingStatus, GradingStatus.Correct)
        }
      }
    }
  }

  test("constraint identities are deterministic and independent of map ordering or other limits") {
    val first = exercise(MaxCommandUsage(occurrencesInCode = Map(BeCallableReference.turtle("forward") -> 1, BeCallableReference.turtle("right") -> 2),
      callsDuringExecution = Map(BeCallableReference.turtle("forward") -> 4)))
    val reordered = exercise(MaxCommandUsage(occurrencesInCode = Map(BeCallableReference.turtle("right") -> 2, BeCallableReference.turtle("forward") -> 1),
      callsDuringExecution = Map(BeCallableReference.turtle("forward") -> 4)))
    assertEquals(first.gradingElements.map(_.key), reordered.gradingElements.map(_.key))
    val changed = exercise(MaxCommandUsage(occurrencesInCode = Map(BeCallableReference.turtle("right") -> 2, BeCallableReference.turtle("forward") -> 0),
      callsDuringExecution = Map(BeCallableReference.turtle("forward") -> 4)))
    assertEquals(first.gradingElements.map(_.key).zip(changed.gradingElements.map(_.key)).count((a, b) => a != b), 1)
  }

  test("limits, individual graders and their results roundtrip through the registered serializers") {
    val original = exercise(MaxCommandUsage(occurrencesInCode = Map(BeCallableReference.turtle("fd") -> 1), callsDuringExecution = Map(BeCallableReference.turtle("forward") -> 4)))
    val restored = List(
      WorkbookElementFactory.serializerRefBasedJson.deserialize(WorkbookElementFactory.serializerRefBasedJson.serialize(original)),
      WorkbookElementFactory.serializerConstructorLike.deserialize(original.toStringConstructorLike))
    restored.foreach { element =>
      assertEquals(element, original)
      assertEquals(element.asInstanceOf[ProgrammingExercise].gradingElements, original.gradingElements)
    }
    val g: ProgrammingTestGrader = original.gradingElements.collectFirst { case g: TurtleCommandUsageGrader => g }.get
    assertEquals(read[ProgrammingTestGrader](write(g)), g)
    assertEquals(readBinary[ProgrammingTestGrader](writeBinary(g)), g)
    unforced(g, loop).map { result =>
      val record = result.record(it.evadid.workbook.abstractions.StateReference("program"))
      assertEquals(read[it.evadid.workbook.abstractions.grading.GradingRecord[AdditionalProgrammingTestInfo]](write(record)), record)
      assertEquals(readBinary[it.evadid.workbook.abstractions.grading.GradingRecord[AdditionalProgrammingTestInfo]](writeBinary(record)), record)
    }
  }

  test("negative maxima and invalid turtle reference names are rejected") {
    intercept[IllegalArgumentException](MaxCommandUsage(occurrencesInCode = Map(BeCallableReference.turtle("forward") -> -1)))
    intercept[IllegalArgumentException](MaxCommandUsage(callsDuringExecution = Map(BeCallableReference.turtle("forward") -> -1)))
    intercept[IllegalArgumentException](MaxCommandUsage(occurrencesInCode = Map(BeCallableReference.turtle("") -> 1)))
    intercept[IllegalArgumentException](exercise(MaxCommandUsage(occurrencesInCode = Map(BeCallableReference.turtle("doRepeat") -> 1))))
    intercept[IllegalArgumentException](exercise(MaxCommandUsage(callsDuringExecution = Map(BeCallableReference.turtle("misspelled") -> 1))))
  }
}
