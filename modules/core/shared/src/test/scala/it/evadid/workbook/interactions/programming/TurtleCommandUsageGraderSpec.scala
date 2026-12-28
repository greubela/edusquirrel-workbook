package it.evadid.workbook.interactions.programming

import it.evadid.vm.execution.turtle.TurtleGraphic

import it.evadid.vm.code.defining.BeCallableReference

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.vm.conversion.intrinsics.TurtleIntrinsics
import it.evadid.workbook.sync.UpdateImportance

import it.evadid.workbook.elements.WorkbookContent

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.core.datastructures.language.AppLanguage.{English, Danish}
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.*
import it.evadid.vm.state.*
import it.evadid.workbook.serialization.WorkbookElementFactory
import it.evadid.workbook.support.TestExecutionContext
import scala.concurrent.Future
import scala.concurrent.ExecutionContext.Implicits.global
import upickle.default.*
import munit.FunSuite
import it.evadid.workbook.abstractions.{ElementId, StateReference}
import it.evadid.workbook.abstractions.grading.Assessment

class TurtleCommandUsageGraderSpec extends FunSuite {
  private def grader(command: String, maximum: Int, measure: CommandUsageMeasure): TurtleCommandUsageGrader =
    TurtleCommandUsageGrader(TurtleIntrinsics.named(command).get.name, maximum, measure, s"limit-$command-$measure")

  private def unforced(testGrader: ProgrammingTestGrader, state: ProgrammingState): Future[GradingResult[ProgrammingState, AdditionalProgrammingTestInfo]] =
    testGrader.resultFor(state, TestExecutionContext())

  private val loop = ProgrammingState.fromRaw("for i in range(4):\n    forward(10)", Python, KnownDependencies.libraries)
  private val target = TurtleGraphic(List.fill(4)(TurtleCommand.Forward(10.0)))

  private def exercise(limits: MaxCommandUsage): ProgrammingExercise =
    ProgrammingExercise.recreateTurtleShape(ElementId("limited-shape"), loop, ShapeTarget.Drawing(target), editorConfig = ProgrammingEditorConfig.beginnerTurtle.copy(maxCommandUsage = limits))

  test("each map entry gets its own required grader, independently of the shape and other limits") {
    val limits = MaxCommandUsage(occurrencesInCode = Map(BeCallableReference.turtle("forward") -> 1, BeCallableReference.turtle("right") -> 0),
      callsDuringExecution = Map(BeCallableReference.turtle("forward") -> 3))
    val interaction = exercise(limits)
    val constraints = interaction.gradingElements.collect { case g: TurtleCommandUsageGrader => g }
    assertEquals(interaction.gradingElements.count(_.isInstanceOf[RecreateShapeGrader]), 1)
    assertEquals(constraints.size, 3)
    assertEquals(constraints.map(_.key).distinct.size, 3)
    assert(constraints.forall(_.importance == GradingImportance.REQUIRED_TEST))
    Future.traverse(interaction.gradingElements)(_.resultFor(loop, TestExecutionContext())).map { results =>
      assertEquals(results.head.verdict, Some(Verdict.Correct))
      assertEquals(results.slice(1, 4).flatMap(_.verdict), List(Verdict.Correct, Verdict.Correct, Verdict.Incorrect))
    }
  }

  test("source and execution limits include the boundary and work across Python, Snap and Java fragments") {
    val cases = List(
      (CommandUsageMeasure.OccurrencesInCode, 1, Verdict.Correct),
      (CommandUsageMeasure.OccurrencesInCode, 0, Verdict.Incorrect),
      (CommandUsageMeasure.CallsDuringExecution, 4, Verdict.Correct),
      (CommandUsageMeasure.CallsDuringExecution, 3, Verdict.Incorrect))
    Future.traverse(List(loop, loop.toSnapStructured, loop.toJavaState)) { state =>
      Future.traverse(cases) { (measure, maximum, expected) =>
        unforced(grader("fd", maximum, measure), state).map { result =>
          assertEquals(result.verdict, Some(expected), clues(state, measure))
          val feedback = result.feedbackInformation.collect { case WorkbookContent.LanguageMapBasedContent(map) => map }.get
          assert(feedback.contentIn(English).map(_.asString).exists(_.contains(maximum.toString)))
          assert(feedback.contentIn(Danish).map(_.asString).exists(_.nonEmpty))
        }
      }
    }
  }

  test("checked Java helper calls are counted once in source and repeatedly during execution") {
    val java = ProgrammingState.fromRaw(
      """class Drawing {
      static void step() { Turtle.forward(10); }
      public static void main(String[] args) {
        for (int i = 0; i < 4; i++) { step(); }
      }
    }""", Java, KnownDependencies.libraries)
    for {
      source <- unforced(grader("forward", 1, CommandUsageMeasure.OccurrencesInCode), java)
      runtime <- unforced(grader("forward", 3, CommandUsageMeasure.CallsDuringExecution), java)
    } yield {
      assertEquals(source.verdict, Some(Verdict.Correct))
      assertEquals(runtime.verdict, Some(Verdict.Incorrect))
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
      assertEquals(allowed.verdict, Some(Verdict.Correct))
      assertEquals(rotation.verdict, Some(Verdict.Incorrect))
      assertEquals(exercise(MaxCommandUsage()).gradingElements.size, 2)
    }
  }

  test("uncalled definitions do not count; untaken branches count in source but not as executed calls") {
    val state = ProgrammingState.fromRaw("def unused():\n    forward(1)\nif False:\n    fd(2)", Python, KnownDependencies.libraries)
    for {
      source <- unforced(grader("forward", 0, CommandUsageMeasure.OccurrencesInCode), state)
      runtime <- unforced(grader("forward", 0, CommandUsageMeasure.CallsDuringExecution), state)
    } yield {
      assertEquals(source.verdict, Some(Verdict.Incorrect))
      assertEquals(runtime.verdict, Some(Verdict.Correct))
    }
  }

  test("partial execution and malformed programs never produce a successful execution-limit result") {
    val infinite = ProgrammingState.fromRaw("while True:\n    pass", Python, KnownDependencies.libraries)
    for {
      source <- unforced(grader("forward", 0, CommandUsageMeasure.OccurrencesInCode), infinite)
      runtime <- unforced(grader("forward", 0, CommandUsageMeasure.CallsDuringExecution), infinite)
      invalid <- unforced(grader("forward", 0, CommandUsageMeasure.OccurrencesInCode), ProgrammingState.fromRaw("forward(", Python, KnownDependencies.libraries))
    } yield {
      assertEquals(source.verdict, Some(Verdict.Correct))
      assert(runtime.failure.nonEmpty)
      assert(invalid.failure.nonEmpty)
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
          assertEquals(user.verdict, Some(Verdict.Correct))
          assertEquals(forbidden.verdict, Some(Verdict.Incorrect), clues(measure))
          assertEquals(one.verdict, Some(Verdict.Correct))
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
      val assessment = result.assessment.get
      assertEquals(read[Assessment[AdditionalProgrammingTestInfo]](write(assessment)), assessment)
      assertEquals(readBinary[Assessment[AdditionalProgrammingTestInfo]](writeBinary(assessment)), assessment)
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
