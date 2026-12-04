package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.vm.test.ProgrammingTestSuite
import it.evadid.workbook.abstractions.grading.GradingImportance.REQUIRED_TEST
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{ProgrammingExercise, ProgrammingExerciseFullJava}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.*
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite
import upickle.default.*

class ProgrammingGradersSpec extends FunSuite {
  private val target = TurtleGraphic(Seq(TurtleCommand.Forward(10.0)))
  private val state = ProgrammingState.fromRaw("forward(10)", Python, TurtleRecreateShapeInteraction.defaultDependencies)
  private val task = LanguageMapContentId("test/task")

  test("checks and optional hint instructions round-trip without serializing runtime scaffolders") {
    val group = ProgrammingGraders(Seq(RecreateShapeGrader(target, REQUIRED_TEST, "shape")), Some(task))
    val encoded = write(group)
    assertEquals(read[ProgrammingGraders](encoded), group)
    assertEquals(readBinary[ProgrammingGraders](writeBinary(group)), group)
    assert(!encoded.contains("ProgrammingHintScaffolder"))
    assert(group.scaffolderFor(state).nonEmpty)
    assert(ProgrammingGraders().scaffolderFor(state).isEmpty)
  }

  test("recreate-shape retains its grading order, keys, live format and hint conditions") {
    val limits = MaxCommandUsage(occurrencesInCode = Map("forward" -> 2))
    val structure = ProgramStructureGrader(ProgramStructureRequirement.NoLoops, "no-loops", task)
    val suite = ProgrammingTestSuite(List(RecreateShapeGrader(target, REQUIRED_TEST, "extra")))
    val exercise = TurtleRecreateShapeInteraction("live-shape", state, target,
      customExerciseConfig = Some(RecreateTurtleDidacticConfig.defaultDidacticConfig.copy(maxCommandUsage = limits)),
      structureTests = Seq(structure), instructionText = Some(task), testSuite = Some(suite))
    val expected = Seq(RecreateShapeGrader(target, REQUIRED_TEST, "live-shape-grader")) ++
      TurtleCommandUsageGrader.forLimits("live-shape", limits) ++ Seq(structure) ++ suite.graders
    assertEquals(exercise.gradingElements, expected)
    assertEquals(exercise.gradingElements.map(_.key), expected.map(_.key))
    assertEquals(exercise.graders.hintTask, Some(task))
    assert(exercise.scaffoldingElement.nonEmpty)
    assert(exercise.copy(instructionText = None).scaffoldingElement.isEmpty)
    assertEquals(exercise.interactionFormat.name, "TurtleRecreateShapeInteractionFormat")
    assertEquals(exercise.keyForSerialization, "live-shape_history")
    assertEquals(exercise.defaultValue, state.withDependencies(exercise.dependencies))
    // Adding the derived group must not change the live exercise definition's wire schema.
    val encoded = TurtleRecreateShapeInteraction.factory.toSerializableElement(exercise)
    assertEquals(TurtleRecreateShapeInteraction.factory.fromSerializedElement(encoded, Map.empty), exercise)
    assert(!write(encoded).contains("availableGraders"))
  }

  test("free and Java exercises use the same check configuration without changing hint availability") {
    val suite = ProgrammingTestSuite(List(RecreateShapeGrader(target, REQUIRED_TEST, "same")))
    val free = ProgrammingExercise("free", Some(suite))
    val java = ProgrammingExerciseFullJava("java", Some(suite), hintTask = Some(task))
    assertEquals(free.graders.availableGraders, java.graders.availableGraders)
    assertEquals(free.gradingElements, suite.graders)
    assertEquals(java.gradingElements, suite.graders)
    assert(free.scaffoldingElement.isEmpty)
    assert(java.scaffoldingElement.nonEmpty)
    assert(java.copy(hintTask = None).scaffoldingElement.isEmpty)
  }
}
