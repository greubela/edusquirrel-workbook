package it.evadid.workbook.content.wip

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind, UnsupportedReason}
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ProgramStructureGrader, RecreateShapeGrader, ShapeTarget}
import it.evadid.workbook.support.TestExecutionContext
import it.evadid.workbook.support.LanguageMapUsage
import munit.FunSuite

import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.Future

import it.evadid.core.util.io.TestFiles

class PrimmPythonWorkbookSpec extends FunSuite {
  private lazy val workbooks = PrimmEdition.values.toList.map(CreatePrimmPythonWorkbook(_).createWorkbook)

  private def usedKeys(value: Any): List[String] = LanguageMapUsage.keys(value, CreatePrimmPythonWorkbook.group)

  private def languageMap(name: String): ujson.Obj =
    ujson.read(TestFiles.read(s"resources/languageMaps/eva/${CreatePrimmPythonWorkbook.group}/map-$name.json")).obj

  private lazy val universalMap = languageMap("universal")

  private def keys(map: ujson.Obj): Set[String] = map.value.keySet.map(_.toLowerCase).toSet

  test("every language-map entry the workbook names exists in German or for all languages") {
    val keys = this.keys(languageMap("de")) ++ this.keys(universalMap)
    assertEquals(workbooks.flatMap(usedKeys).distinct.filterNot(keys), Nil)
  }

  test("a worksheet's program is shown as the editors start from it") {
    PrimmEdition.values.flatMap(_.sheets).foreach { sheet =>
      val shown = universalMap(s"${sheet.stem}Program")("code")("Python").str
      assertEquals(shown + "\n", sheet.program, sheet.stem)
    }
  }

  test("element IDs are unique") {
    workbooks.foreach { workbook =>
      val ids = workbook.allChildrenFullSubtree.map(_.elementId)
      assertEquals(ids.diff(ids.distinct), Nil)
    }
  }

  test("every program the editors start from can be represented in every language, but the Caesar sheet's loop over a text") {
    val programs = workbooks.flatMap(_.allChildrenFullSubtree).collect { case exercise: ProgrammingExercise => exercise.elementId -> exercise.initProgram }
    assert(programs.nonEmpty)
    // The shared model does not loop over a text's characters yet, so these editors do not run either (open point in the
    // migration notes).
    def textLoop(id: ElementId, messages: Seq[Diagnostic]) = id.text.startsWith("primm-caesar-") && messages.nonEmpty &&
      messages.forall(_.kind == DiagnosticKind.Unsupported(UnsupportedReason.IterateCollections))
    val failures = programs.flatMap { (id, program) =>
      val result = ProgrammingStateConverter.convertToLanguage(program, Java)
      Option.when((result.toOption.isEmpty || result.losesFunctionality) && !textLoop(id, result.messages))(s"$id: ${result.messages}")
    }
    assertEquals(failures, Nil)
  }

  test("a task's drawing and loop checks accept its sample solution") {
    val exercises = workbooks.flatMap(_.allChildrenFullSubtree).collect { case exercise: ProgrammingExercise => exercise }
    val checked = exercises.flatMap(exercise => exercise.graders.sampleSolution.toList.flatMap(solution =>
      exercise.graders.availableGraders.collect { case grader: (RecreateShapeGrader | ProgramStructureGrader) => (exercise.elementId, grader, solution) }))
    assert(checked.nonEmpty)
    Future.traverse(checked) { (id, grader, solution) =>
      grader.resultFor(solution, TestExecutionContext()).map(result => Option.when(!result.verdict.contains(Verdict.Correct))(s"$id ${grader.key}: $result"))
    }.map(failures => assertEquals(failures.flatten, Nil))
  }

  test("a task's drawing check asks for the colours its sample solution sets") {
    val shapes = workbooks.flatMap(_.allChildrenFullSubtree).collect { case exercise: ProgrammingExercise => exercise }.flatMap(exercise =>
      exercise.graders.sampleSolution.toList.flatMap(solution =>
        exercise.graders.availableGraders.collect { case grader: RecreateShapeGrader => (grader, solution) }))
    assert(shapes.forall(_._1.comparison.colors))
    val square = "from turtle import *\n\npencolor(\"blue\")\npensize(2)\nfor i in range(4):\n    forward(100)\n    right(90)\n"
    val grader = shapes.map(_._1).find(_.target == ShapeTarget.SampleSolution(CreatePrimmPythonWorkbook.program(square))).get
    val recolored = CreatePrimmPythonWorkbook.program(square.replace("blue", "red"))
    grader.resultFor(recolored, TestExecutionContext()).map(result => assertEquals(result.verdict, Some(Verdict.Incorrect)))
  }
}
