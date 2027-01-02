package it.evadid.workbook.interactions.programming

import it.evadid.workbook.abstractions.feedback.FeedbackState

import it.evadid.vm.execution.{FunctionReference, ProgramValue}

import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel}
import it.evadid.workbook.elements.{ContentView, ProgramSource, StepSource}
import it.evadid.workbook.sync.UpdateImportance

import it.evadid.core.datastructures.language.AppLanguage.{English, German, Java, Python, SnapLanguage}
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap, LanguageMapContentId}
import it.evadid.vm.execution.ProgramEntry
import it.evadid.vm.execution.data.SudokuGrid
import it.evadid.vm.execution.ExecutionLimits
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.abstractions.grading.{GradingImportance, Verdict}
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.*
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.DataExpectation.*
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.ExecutionContextInformation
import munit.FunSuite
import upickle.default.*
import it.evadid.vm.execution.ProgramRun

import scala.concurrent.ExecutionContext
import it.evadid.workbook.serialization.WorkbookElementFactory

class ProgramDataTestGraderSpec extends FunSuite {

  extension (grader: ProgramDataTestGrader) {
    /** The verdict of `state`'s static run as `grader` requests it. */
    private def evaluateStatically(state: ProgrammingState) = grader.evaluate(ProgramRun.of(state, grader.run))
  }

  private given ExecutionContext = ExecutionContext.global

  private val description = LanguageMapContentId("test/description")

  private def python(code: String): ProgrammingState = ProgrammingState.fromRaw(code, Python)

  private def grader(function: String, argument: ProgramValue, expectations: DataExpectation*) =
    ProgramDataTestGrader("data-test", description, ProgramEntry.call(function, argument), expectations)

  private def german(result: (Verdict, Option[LanguageMap[AppLanguage.HumanLanguage]])) =
    result._2.map(_.getInLanguage(German)).getOrElse("")

  private val swap = "def tausche(liste: list[int], i, j):\n    gemerkt = liste[i]\n    liste[i] = liste[j]\n    liste[j] = gemerkt\n\n"
  private val bubble = python(swap +
    """def sortiere(liste: list[int]):
      |    n = len(liste)
      |    for d in range(n):
      |        for i in range(n - 1 - d):
      |            if liste[i] > liste[i + 1]:
      |                tausche(liste, i, i + 1)
      |""".stripMargin)
  private val selection = python(swap +
    """def sortiere(liste: list[int]):
      |    n = len(liste)
      |    for i in range(n):
      |        k = i
      |        for j in range(i + 1, n):
      |            if liste[j] < liste[k]:
      |                k = j
      |        if k != i:
      |            tausche(liste, i, k)
      |""".stripMargin)
  private val values = Seq(5, 1, 4, 2, 8)
  private val list = ProgramValue.NumberList(values)
  private val puzzle = ProgramValue.NumberList(SudokuGrid.default.cells)

  test("list expectations accept the right result and explain a wrong one") {
    assertEquals(grader("sortiere", list, ListEquals(Seq(1, 2, 4, 5, 8))).evaluateStatically(bubble)._1, Verdict.Correct)
    val wrong = grader("sortiere", list, ListEquals(Seq(8, 5, 4, 2, 1))).evaluateStatically(bubble)
    assertEquals(wrong._1, Verdict.Incorrect)
    assert(german(wrong).contains("[8, 5, 4, 2, 1]") && german(wrong).contains("[1, 2, 4, 5, 8]"), german(wrong))
    assert(wrong._2.get.getInLanguage(English).contains("should be"))
  }

  test("command expectations distinguish bubble sort from selection sort") {
    val bubbleRules = Seq(OnlyAdjacentSwaps, SwapCount(ProgramDataTestGrader.inversions(values)))
    assertEquals(grader("sortiere", list, bubbleRules *).evaluateStatically(bubble)._1, Verdict.Correct)
    val bySelection = grader("sortiere", list, bubbleRules *).evaluateStatically(selection)
    assertEquals(bySelection._1, Verdict.Incorrect)
    assert(german(bySelection).contains("benachbarte"), german(bySelection))
    assertEquals(grader("sortiere", list, UsesListOperation(ListOperation.Set), OnlySwapChanges).evaluateStatically(selection)._1, Verdict.Correct)
    assert(german(grader("sortiere", list, AvoidsListOperation(ListOperation.Set)).evaluateStatically(selection)).contains("set"))
    val overwriting = python("def sortiere(liste: list[int]):\n    liste[0] = 1\n")
    assert(german(grader("sortiere", list, OnlySwapChanges).evaluateStatically(overwriting)).contains("Vertauschen"))
    assert(german(grader("sortiere", list, SwapCount(0)).evaluateStatically(selection)).contains("genau 0"))
  }

  test("inversions count the pairs in the wrong order") {
    assertEquals(ProgramDataTestGrader.inversions(Seq(5, 1, 4, 2, 8)), 4)
    assertEquals(ProgramDataTestGrader.inversions(Seq(1, 2, 3)), 0)
    assertEquals(ProgramDataTestGrader.inversions(Seq(3, 2, 1)), 3)
    assertEquals(ProgramDataTestGrader.inversions(Seq(2, 2)), 0)
  }

  test("return and sudoku expectations check the value and the grid") {
    val fits = python("def leer(feld: list[int]):\n    return feld[2] == 0\ndef fuelle(feld: list[int]):\n    feld[2] = 4\n    feld[4 * 9 + 3] = 8\n    feld[80] = 9\n    return True\n")
    assertEquals(grader("leer", puzzle, Returns(true)).evaluateStatically(fits)._1, Verdict.Correct)
    assert(german(grader("leer", puzzle, Returns(false)).evaluateStatically(fits)).contains("false"))
    assertEquals(grader("fuelle", puzzle, Returns(true), SudokuSolved).evaluateStatically(fits)._1, Verdict.Correct)
    assert(german(grader("fuelle", puzzle, SudokuUnchanged).evaluateStatically(fits)).contains("entfernt"))
    val partial = python("def fuelle(feld: list[int]):\n    feld[2] = 4\n")
    assert(german(grader("fuelle", puzzle, SudokuSolved).evaluateStatically(partial)).contains("2 Felder"))
    val clash = python("def fuelle(feld: list[int]):\n    feld[2] = 3\n    feld[4 * 9 + 3] = 8\n    feld[80] = 9\n")
    assert(german(grader("fuelle", puzzle, SudokuSolved).evaluateStatically(clash)).contains("doppelt"))
    val overwritten = python("def fuelle(feld: list[int]):\n    feld[0] = 2\n    feld[2] = 4\n    feld[4 * 9 + 3] = 8\n    feld[80] = 9\n")
    assertEquals(grader("fuelle", puzzle, SudokuSolved).evaluateStatically(overwritten)._1, Verdict.Incorrect, "a given number changed")
  }

  test("conversion problems, runtime errors and endless loops are incorrect with an explanation") {
    val unsupported = grader("f", list, ListEquals(Nil)).evaluateStatically(ProgrammingState.fromRaw("public class Main { void broken( }", Java))
    assertEquals(unsupported._1, Verdict.Incorrect)
    // Unreadable source stops the run where it is reached (D7 of docs/architecture/messages.md), as a runtime error does.
    assert(german(unsupported).startsWith("Beim Ausführen trat ein Fehler auf"), german(unsupported))
    val missing = grader("fehlt", list, ListEquals(Nil)).evaluateStatically(bubble)
    assert(german(missing).contains("does not define fehlt"))
    val outside = grader("f", list, ListEquals(Nil)).evaluateStatically(python("def f(liste: list[int]):\n    print(liste[99])\n"))
    assert(german(outside).startsWith("Beim Ausführen trat ein Fehler auf"))
    val endless = ProgramDataTestGrader("loop", description, ProgramEntry.call("f", list), Seq(ListEquals(Nil)),
      limits = ExecutionLimits(maxLoopIterations = 20)).evaluateStatically(python("def f(liste: list[int]):\n    while True:\n        print(len(liste))\n"))
    assert(german(endless).contains("Endlosschleife"))
  }

  test("hidden tests report their status without feedback, and grading runs only on request") {
    val hidden = ProgramDataTestGrader("hidden", description, ProgramEntry.call("sortiere", list), Seq(ListEquals(Nil)), GradingImportance.HIDDEN_TEST)
    hidden.resultFor(bubble, ExecutionContextInformation.default).map { result =>
      assertEquals((result.verdict, result.feedbackInformation), (Some(Verdict.Incorrect), None))
      assert(!hidden.shouldRunGrader(forceGrading = false, UpdateImportance.MAJOR))
    }
  }

  test("graders round-trip through the programming-test codec, including description arguments") {
    val original = ProgramDataTestGrader("sort-0", InteractionEditorLabel.SortSteps("TestList"),
      ProgramEntry.call("sortiere", ProgramValue.NumberList(Seq(3, 1)), ProgramValue.Number(2)), Seq(ListEquals(Seq(1, 3)), SudokuUnchanged, Returns(true)),
      publicDescriptionArguments = Map("list" -> "[3, 1]"))
    assertEquals(read[ProgrammingTestGrader](write[ProgrammingTestGrader](original)), original)
    assertEquals(readBinary[ProgrammingTestGrader](writeBinary[ProgrammingTestGrader](original)), original)
    intercept[IllegalArgumentException](ProgramDataTestGrader("x", description, ProgramEntry.call("f", list), Nil))
    intercept[IllegalArgumentException](ProgramDataTestGrader(" x", description, ProgramEntry.call("f", list), Seq(SudokuSolved)))
  }

  test("sort exercises generate one test per list with the method's rules and readable descriptions") {
    val tests = SortListTests.graders(ElementId("sort"), "sortiere", Seq(Seq(3, 1, 2), Nil), SortingMethod.BubbleSort)
    assertEquals(tests.map(_.testId), Seq("sort-sort-0", "sort-sort-1"))
    assertEquals(tests.map(_.publicDescriptionArguments("list")), Seq("[3, 1, 2]", "[]"))
    assertEquals(tests.head.expectations, Seq(ListEquals(Seq(1, 2, 3)), OnlyAdjacentSwaps, SwapCount(2)))
    assertEquals(SortListTests.methodExpectations(SortingMethod.SwapsOnly, Seq(2, 1)), Seq(OnlySwapChanges))
    assertEquals(SortListTests.methodExpectations(SortingMethod.AnyMethod, Seq(2, 1)), Nil)
    val exercise = ProgrammingExercise.sortList(ElementId("sort"), python("def sortiere(liste: list[int]):\n    pass\n"), "sortiere",
      testLists = Seq(Seq(3, 1, 2), Nil), method = SortingMethod.BubbleSort)
    assertEquals(exercise.gradingElements.collect { case test: ProgramDataTestGrader => test }, tests)
    assertEquals(exercise.dataView.map(_.call), Some[ProgramEntry.Call](ProgramEntry.Call(FunctionReference("sortiere"),
      Seq(ProgramValue.NumberList(SortListTests.defaultExample)))))
    assertEquals(exercise.dataView.flatMap(_.startingList), Some(SortListTests.defaultExample))
    assertEquals(exercise.overviewPreviews.map(_.view), Seq(ContentView.Steps(StepSource.NumberList(ProgramSource.OwnAnswer, exercise.dataView.get))))
  }

  test("sort exercise tests pass for a correct solution in every allowed method and reject invalid configurations") {
    val statuses = for method <- SortingMethod.values.toSeq; test <- SortListTests.graders(ElementId("sort"), "sortiere", SortListTests.defaultTestLists, method)
      yield test.evaluateStatically(bubble)._1
    assert(statuses.forall(_ == Verdict.Correct), statuses)
    intercept[IllegalArgumentException](ProgrammingExercise.sortList(ElementId("sort"), bubble, "sortiere", testLists = Nil))
    intercept[IllegalArgumentException](ProgrammingExercise.sortList(ElementId("sort"), bubble, " "))
    intercept[IllegalArgumentException](ProgrammingExercise.sortList(ElementId("sort"), bubble, "sortiere", allowedLanguages = Nil))
    // In Snap the sort block receives the list as its input, so a block solution passes the same tests.
    val blocks = ProgrammingState.fromRaw(bubble.toSnapXml, SnapLanguage)
    val snapStatuses = SortListTests.graders(ElementId("sort"), "sortiere", SortListTests.defaultTestLists, SortingMethod.AnyMethod).map(_.evaluateStatically(blocks)._1)
    assert(snapStatuses.forall(_ == Verdict.Correct), snapStatuses)
  }

  test("full Java exercises keep their data view and instruction through serialization") {
    val element = ProgrammingExercise.java(ElementId("java-data"), instructionText = Some(description), dataView = Some(ExerciseDataView.Sudoku("loese", Seq(puzzle))))
    val restored = WorkbookElementFactory.serializerRefBasedJson.deserialize(
      WorkbookElementFactory.serializerRefBasedJson.serialize(element))
    assertEquals(restored, element)
  }
}
