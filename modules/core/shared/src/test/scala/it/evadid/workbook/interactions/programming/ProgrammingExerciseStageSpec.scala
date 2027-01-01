package it.evadid.workbook.interactions.programming

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.elements.structure.WorkbookLevel
import it.evadid.workbook.abstractions.grading.Assessment

import it.evadid.core.datastructures.language.AppLanguage.{English, Java}
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.workbook.abstractions.grading.{GradedState, GradingResult, Verdict}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.elements.structure.{ExerciseContainer, Workbook, WorkbookSection}
import it.evadid.workbook.history.{InteractionHistory, InteractionState}
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.reports.InteractionProgress
import it.evadid.workbook.serialization.SerializedWorkbook
import it.evadid.workbook.sync.UpdateImportance
import munit.FunSuite

import java.time.Instant
import scala.util.Try

/** Stages of one programming exercise (docs/architecture/programming-exercise-stages.md): several tasks over one answer. */
class ProgrammingExerciseStageSpec extends FunSuite {
  private def text(id: String) = LanguageMapContentId(s"ui/$id")

  private val first = ProgrammingUnitTestGrader("first", "assert first() == 1")
  private val second = ProgrammingUnitTestGrader("second", "assert second() == 2")
  private val exercise = ProgrammingExercise(ElementId("shared"), ProgrammingState.fromRaw("public class A {\n}\n", Java),
    ProgrammingEditorConfig.java, ProgrammingGraders(Seq(first, second)))
  private val stage1 = ProgrammingExerciseStage(ElementId("stage-1"), exercise, text("task-1"), Seq("first"))
  private val stage2 = ProgrammingExerciseStage(ElementId("stage-2"), exercise, text("task-2"), Seq("first", "second"))
  private val section = WorkbookSection(ElementId("staged"), WorkbookSectionMetadata(text("section")), Seq(
    ExerciseContainer(ElementId("box-1"), text("box-1"), Seq(stage1)),
    ContentDisplay(ElementId("between"), WorkbookContent(text("between"))),
    stage2))
  private val workbook = Workbook(WorkbookId("ui/staged"), WorkbookMetadata(Set.empty, Set.empty, text("title"), LanguageConfig(Seq(English))),
    Seq(section))

  test("stages are tasks and graded parts of their own over the one shared exercise") {
    assertEquals(section.tasks.map(_.elementId), Seq(ElementId("box-1"), ElementId("stage-2")))
    assertEquals(workbook.allInteractionsInThisInstance.map(_.elementId), Seq(ElementId("shared")))
    assertEquals(workbook.partsInReadingOrder(WorkbookLevel.default).map(_._2.element.elementId), Seq(ElementId("stage-1"), ElementId("stage-2")))
    assert(workbook.partsInReadingOrder(WorkbookLevel.default).forall(_._2.interaction eq exercise))
  }

  test("a stage checks the tests it names and the exercise's checks that hold in every stage") {
    val always = exercise.gradingElements.filterNot(exercise.graders.availableGraders.contains)
    assert(always.nonEmpty)
    assertEquals(stage1.part.graders, first +: always)
    assertEquals(stage2.part.graders, Seq(first, second) ++ always)
    intercept[IllegalArgumentException](ProgrammingExerciseStage(ElementId("unknown"), exercise, text("task"), Seq("third")))
    intercept[IllegalArgumentException](ProgrammingExerciseStage(ElementId("texted"), exercise.copy(instructionText = Some(text("own"))),
      text("task"), Seq("first")))
  }

  test("a stage offers its own hint cards, which the shared exercise holds") {
    val cards = Seq(Seq(text("card-1")), Seq(text("card-2"), text("card-3")))
    val hinted = exercise.copy(graders = exercise.graders.copy(stageHintCards = cards))
    val scaffolders = cards.map(row => ProgrammingExerciseStage(ElementId("hinted"), hinted, text("task"), Seq("first"), hintCards = row).part.scaffolders)
    assertEquals(scaffolders.map(_.size), Seq(1, 1))
    assertEquals(scaffolders.flatten, hinted.scaffoldingElements.map(_.reference))
    assertEquals(stage1.part.scaffolders, Nil)
    intercept[IllegalArgumentException](ProgrammingExerciseStage(ElementId("unknown"), hinted, text("task"), Seq("first"), hintCards = Seq(text("card-4"))))
  }

  test("each stage reports the one answer on its own graders") {
    val answer = ProgrammingState.fromRaw("public class A {\n  static int first() {\n    return 1;\n  }\n}\n", Java)
    val passed = exercise.gradingElements.filterNot(_ == second)
    val history = InteractionHistory.empty(exercise.interactionFormat)
      .addState(InteractionState(answer, UpdateImportance.MAJOR, Instant.now()))
      .addGrading(GradedState(answer, (passed.map(grader => grader -> GradingResult.completed(grader, answer, Assessment(Verdict.Correct))) :+
        (second -> GradingResult.completed(second, answer, Assessment(Verdict.Incorrect)))).toMap))
    assertEquals(stage1.part.report(Try(history)).progress, InteractionProgress.Correct)
    assertEquals(stage2.part.report(Try(history)).progress, InteractionProgress.PartiallyCorrect)
  }

  test("a saved workbook restores the stages around one shared exercise") {
    val restored = SerializedWorkbook.fromElement(workbook).toElement.asInstanceOf[Workbook]
    val stages = restored.partsInReadingOrder(WorkbookLevel.default).map(_._2.element).collect { case stage: ProgrammingExerciseStage => stage }
    assertEquals(stages.map(stage => stage.elementId -> stage.checkedTests), Seq(ElementId("stage-1") -> Seq("first"), ElementId("stage-2") -> Seq("first", "second")))
    assert(stages.head.exercise eq stages(1).exercise)
  }
}
