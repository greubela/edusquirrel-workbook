package it.evadid.workbook.interactions.programming

import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.workbook.abstractions.ElementId

import it.evadid.vm.execution.turtle.TurtleGraphic

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.workbook.abstractions.grading.GradingImportance.{OPTIONAL_TEST, REQUIRED_TEST}

import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.*
import it.evadid.vm.state.ProgrammingState
import munit.FunSuite
import upickle.default.*

class ProgrammingGradersSpec extends FunSuite {
  private val target = TurtleGraphic(Seq(TurtleCommand.Forward(10.0)))
  private val state = ProgrammingState.fromRaw("from turtle import *\n\nforward(10)", Python, ProgrammingExercise.defaultDependencies)
  private val task = LanguageMapContentId("test/task")

  test("checks and optional hint instructions round-trip without serializing runtime scaffolders") {
    val group = ProgrammingGraders(Seq(RecreateShapeGrader(ShapeTarget.Drawing(target), REQUIRED_TEST, "shape")), Some(task))
    val encoded = write(group)
    assertEquals(read[ProgrammingGraders](encoded), group)
    assertEquals(readBinary[ProgrammingGraders](writeBinary(group)), group)
    assert(!encoded.contains("LlmChatScaffolder"))
    assert(group.scaffoldersFor(state).nonEmpty)
    assert(ProgrammingGraders().scaffoldersFor(state).isEmpty)
  }

  test("recreate-shape retains its task grader keys, live format and hint conditions") {
    val limits = MaxCommandUsage(occurrencesInCode = Map(TurtleOperations.reference("forward") -> 2))
    val structure = ProgramStructureGrader(ProgramStructureRequirement.NoLoops, "no-loops", task)
    val tests = List(RecreateShapeGrader(ShapeTarget.Drawing(target), REQUIRED_TEST, "extra"))
    val exercise = ProgrammingExercise.recreateTurtleShape(ElementId("live-shape"), state, ShapeTarget.Drawing(target), editorConfig = ProgrammingEditorConfig.beginnerTurtle.copy(maxCommandUsage = limits), graders = ProgrammingGraders(Seq(structure) ++ tests), instructionText = Some(task))
    val expected = Seq(RecreateShapeGrader(ShapeTarget.Drawing(target), REQUIRED_TEST, "live-shape-grader")) ++
      Seq(structure) ++ tests ++ CommandUsageGrader.forLimits(ElementId("live-shape"), limits) :+ ProgrammingPermissionsGrader(exercise.editorConfig, "live-shape-permissions", OPTIONAL_TEST)
    assertEquals(exercise.gradingElements, expected)
    assertEquals(exercise.gradingElements.map(_.key), expected.map(_.key))
    assertEquals(exercise.graders.hintTask, Some(task))
    assert(exercise.scaffoldingElements.nonEmpty)
    assert(exercise.copy(graders = exercise.graders.copy(hintTask = None)).scaffoldingElements.isEmpty)
    assertEquals(exercise.interactionFormat.persistedName, "ProgrammingExerciseFormat")
    assertEquals(exercise.keyForSerialization, "live-shape_history")
    assertEquals(exercise.defaultValue, state.updateDependencies(_ ++ exercise.defaultValue.availableDependencies))
    // Definitions use the consolidated model; persisted answers retain their live format.
    val encoded = ProgrammingExercise.factory.toSerializableElement(exercise)
    assertEquals(ProgrammingExercise.factory.fromSerializedElement(encoded, Map.empty), Right(exercise))
    assert(write(encoded).contains("availableGraders"))
  }

  test("free and Java exercises use the same check configuration without changing hint availability") {
    val tests = List(RecreateShapeGrader(ShapeTarget.Drawing(target), REQUIRED_TEST, "same"))
    val free = ProgrammingExercise.free(ElementId("free"), graders = ProgrammingGraders(tests))
    val java = ProgrammingExercise.java(ElementId("java"), graders = ProgrammingGraders(tests, Some(task)))
    assertEquals(free.graders.availableGraders, java.graders.availableGraders)
    assertEquals(free.graders.availableGraders, tests)
    assertEquals(java.graders.availableGraders, tests)
    assert(free.scaffoldingElements.isEmpty)
    assert(java.scaffoldingElements.nonEmpty)
    assert(java.copy(graders = java.graders.copy(hintTask = None)).scaffoldingElements.isEmpty)
  }
  test("the primary model preserves the self-contained initial state and serializes only configuration") {
    val rules = ProgrammingEditorConfig(allowedDependencies = Nil)
    val exercise = ProgrammingExercise(ElementId("typed-state"), state, rules)
    assertEquals(exercise.initProgram, state)
    assertEquals(exercise.defaultValue, state)
    assertEquals(read[ProgrammingExercise](write(exercise)), exercise)
    assertEquals(readBinary[ProgrammingExercise](writeBinary(exercise)), exercise)
    assert(!write(exercise).contains("scaffoldingElement"))
    val permission = exercise.gradingElements.collectFirst { case check: ProgrammingPermissionsGrader => check }.get
    assert(permission.violations(exercise.defaultValue).nonEmpty, "rules check an answer without removing its libraries")
  }

  test("provided projects are read-only and ungraded, retaining the original resource for download") {
    val project = ProgrammingExercise.exploreProject(ElementId("explore"), "workbookresources/project.xml")
    assert(project.editorConfig.readOnly)
    assertEquals(project.providedProject, Some("workbookresources/project.xml"))
    assertEquals(project.gradingElements, Nil)
    assert(project.scaffoldingElements.isEmpty)
    assertEquals(read[ProgrammingExercise](write(project)), project)
    intercept[IllegalArgumentException](project.copy(editorConfig = project.editorConfig.copy(readOnly = false)))
  }

  test("the chat's LLM reads the starting program and the sample solution, learners neither") {
    val solution = ProgrammingState.fromRaw("from turtle import *\n\nforward(10)\nforward(10)", Python, ProgrammingExercise.defaultDependencies)
    val preface = ProgrammingGraders(hintTask = Some(task), sampleSolution = Some(solution)).scaffoldersFor(state).flatMap(_.chatPreface)
    val kinds = preface.map(_.kind)
    assert(kinds.exists { case it.evadid.workbook.interactions.gpt.chat.ChatEntry.Kind.Template(code) => code.codeLanguage.contains(Python); case _ => false }, kinds)
    assert(kinds.exists { case _: it.evadid.workbook.interactions.gpt.chat.ChatEntry.Kind.SampleSolution => true; case _ => false }, kinds)
    assert(preface.forall(_.audience == it.evadid.workbook.interactions.gpt.chat.ChatEntry.Audience.Teacher))
  }

  test("a program's plain text says when the workbook cannot read the draft") {
    def plain(code: String) = it.evadid.workbook.abstractions.PlainAnswer.ofProgram(ProgrammingState.fromRaw(code, Python, ProgrammingExercise.defaultDependencies))

    assertEquals(plain("forward(10)").text, "forward(10)")
    assert(plain("forward(10\nif").text.startsWith("(the workbook cannot read this draft"), plain("forward(10\nif").text)
    assert(plain("forward(10\nif").text.endsWith("forward(10\nif"))
  }

  test("an answer apart from its editor is shown in the line's views of that answer, never of the current one") {
    val exercise = ProgrammingExercise.recreateTurtleShape(ElementId("shown"), state, ShapeTarget.Drawing(target))
    val answer = ProgrammingState.fromRaw("from turtle import *\n\nforward(20)", Python, ProgrammingExercise.defaultDependencies)
    val views = exercise.answerContent(answer).collect { case derived: it.evadid.workbook.elements.WorkbookContent.DerivedContent => derived.view }
    assert(views.nonEmpty)
    assert(views.forall(view => view.programs.nonEmpty && view.programs.forall(_ == it.evadid.workbook.elements.ProgramSource.Fixed(answer))), views)
  }
}
