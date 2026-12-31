package it.evadid.workbook.content

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.util.io.TestFiles
import it.evadid.vm.execution.unittest.CPythonRuntime
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.content.wip.CreateFaceRecognitionWorkbook
import it.evadid.workbook.elements.structure.WorkbookLevel
import it.evadid.workbook.interactions.programming.ProgrammingExerciseStage
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.support.LanguageMapUsage
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}

/** The face recognition workbook names only entries its language map has, and its two stages of the k-nearest-neighbours
  * program fail the starting program and pass a solution, run in Python as Pyodide runs them (here a local CPython).
  */
class FaceRecognitionWorkbookSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val workbook = CreateFaceRecognitionWorkbook().createWorkbook
  private val stages = workbook.partsInReadingOrder(WorkbookLevel.default).map(_._2.element).collect { case stage: ProgrammingExerciseStage => stage }

  test("every language-map entry the workbook names exists in German") {
    val group = CreateFaceRecognitionWorkbook.group
    val german = ujson.read(TestFiles.read(s"resources/languageMaps/eva/$group/map-de.json")).obj.keySet.map(_.toLowerCase).toSet
    assertEquals(LanguageMapUsage.keys(workbook, group).distinct.filterNot(german), Nil)
  }

  private val solution = CreateFaceRecognitionWorkbook.startingProgram
    .replace("    d = 0.0\n    # TODO\n", "    d = math.sqrt((P1[0] - P2[0]) ** 2 + (P1[1] - P2[1]) ** 2)\n")
    .replace("    kennzeichnung = \"\"\n    # TODO\n",
      """    anzahl = {}
        |    for i in range(k):
        |        kennzeichen = kennzeichnungen[reihenfolge[i]]
        |        anzahl[kennzeichen] = anzahl.get(kennzeichen, 0) + 1
        |    kennzeichnung = ""
        |    for kandidat in anzahl:
        |        if kennzeichnung == "" or anzahl[kandidat] > anzahl[kennzeichnung]:
        |            kennzeichnung = kandidat
        |""".stripMargin)

  /** Each test's verdict on `state`, by its id. */
  private def verdicts(state: ProgrammingState): Future[Map[String, Verdict]] = Future.traverse(stages.last.exercise.graders.availableGraders.collect {
    case grader: ProgrammingUnitTestGrader => grader
  })(grader => grader.gradeState(state, CPythonRuntime.client).map(grader.testId -> _.verdict)).map(_.toMap)

  test("the starting program solves no stage, a solution solves them all") {
    assume(CPythonRuntime.available, "python3 is not installed")
    assertEquals(stages.size, 2)
    assertNotEquals(solution, CreateFaceRecognitionWorkbook.startingProgram)
    for {
      failed <- verdicts(stages.head.exercise.initProgram)
      passed <- verdicts(ProgrammingState.fromRaw(solution, Python))
    } yield {
      assert(stages.forall(_.checkedTests.exists(failed(_) != Verdict.Correct)), failed.toString)
      assert(passed.values.forall(_ == Verdict.Correct), passed.toString)
    }
  }
}
