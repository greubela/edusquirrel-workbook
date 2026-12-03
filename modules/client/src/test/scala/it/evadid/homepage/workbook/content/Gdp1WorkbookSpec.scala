package it.evadid.homepage.workbook.content

import it.evadid.workbook.sync.UpdateImportance

import munit.FunSuite
import it.evadid.core.datastructures.language.AppLanguage.{SnapLanguage, Python, Java}
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapCodeEditorConfig
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.*
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateInternalRepresentation}
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{ExerciseDataView, ProgramDataTestGrader, ProgrammingExerciseFullJava, SortListExercise}
import it.evadid.workbook.abstractions.grading.{GradingResult, GradingStatus, WorkbookInteractionGrader}
import it.evadid.workbook.interactions.programming.AdditionalProgrammingTestInfo
import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.workbook.abstractions.InteractionFormat.TurtleRecreateShapeInteractionFormat
import it.evadid.workbook.history.InteractionHistory
import scala.concurrent.{ExecutionContext, Future}
import upickle.default.*

class Gdp1WorkbookSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global
  private val workbook = CreateGdp1Workbook(null).createWorkbook
  private val tasks = (1 to 7).map(number => workbook.allContainedInteractionsById(s"2026GdP1-task-$number")
    match { case task: TurtleRecreateShapeInteraction => task; case other => fail(s"Unexpected task: $other") })
  private val square = "forward(100)\nright(90)\n" * 4
  private val loop = "for i in range(4):\n    forward(100)\n    right(90)\n"
  private val advance = "penup()\nforward(200)\npendown()\n"
  private val squares = "for j in range(5):\n" + indent(loop + advance)
  private def indent(code: String): String = code.linesIterator.map("    " + _).mkString("\n") + "\n"
  private val function = "def quadrat():\n" + indent(loop)
  private val withFunction = function + "for j in range(5):\n" + indent("quadrat()\n" + advance)
  private val parameterFunction = "def quadrat(distanz):\n    for i in range(4):\n        forward(distanz)\n        right(90)\n"
  private val parameterAdvance = "penup()\nforward(distanz + 100)\npendown()\n"
  private val increasing = parameterFunction + "distanz = 100\nfor j in range(5):\n" +
    indent("quadrat(distanz)\n" + parameterAdvance + "distanz = distanz + 100\n")
  private val alternating = parameterFunction + "distanz = 100\nfor j in range(5):\n" +
    indent("quadrat(distanz)\n" + parameterAdvance + "if distanz == 100:\n    distanz = 200\nelse:\n    distanz = 100\n")
  private val oriented = "def quadrat(distanz, richtung):\n    for i in range(4):\n        forward(distanz)\n        right(90 * richtung)\n" +
    "distanz = 100\nfor j in range(5):\n" + indent("if j == 2:\n    quadrat(distanz, -1)\nelse:\n    quadrat(distanz, 1)\n" +
      parameterAdvance + "if distanz == 100:\n    distanz = 200\nelse:\n    distanz = 100\n")
  private val solutions = Seq(square, loop, squares, withFunction, increasing, alternating, oriented)

  /** `code` as an answer of the drawing `task`, with the task's libraries. */
  private def answer(task: TurtleRecreateShapeInteraction, code: String): ProgrammingStateInternalRepresentation =
    ProgrammingStateInternalRepresentation.fromRaw(code, Python, task.dependencies)

  /** Requests every grader of a programming task for `state`, as the check button does. */
  private def grade(graders: Seq[WorkbookInteractionGrader[ProgrammingState, AdditionalProgrammingTestInfo]], state: ProgrammingState)
      : Future[Seq[GradingResult[ProgrammingState, AdditionalProgrammingTestInfo]]] =
    Future.traverse(graders)(_.gradeStateSafe(state, true, UpdateImportance.MAJOR, ExecutionContextInformation.default))

  tasks.zip(solutions).zipWithIndex.foreach { case ((task, source), index) =>
    test(s"task ${index + 1}: an independently authored solution passes every drawing and structure test") {
      grade(task.gradingElements, answer(task, source)).map { results =>
        results.foreach(result => assert(result.gradingStatus.isCorrect, clues(task.elementId, result.grader, result.gradingStatus)))
      }
    }
  }

  test("row targets run horizontally and match the described orientation") {
    // Screen (SVG) coordinates: y grows downward, so squares below the shared line have y >= 0.
    def boxes(graphic: TurtleGraphic) = graphic.renderLines.grouped(4).map { lines =>
      val points = lines.flatMap(line => Seq(line.start, line.end))
      (points.map(_.x).min, points.map(_.x).max, points.map(_.y).min, points.map(_.y).max)
    }.toSeq
    val sizes = Seq(100, 200, 100, 200, 100)
    val starts = sizes.scanLeft(0)((x, side) => x + side + 100).init
    val expected = sizes.zip(starts).zipWithIndex.map { case ((side, x), index) =>
      if index == 2 then (x.toDouble, (x + side).toDouble, -side.toDouble, 0.0) else (x.toDouble, (x + side).toDouble, 0.0, side.toDouble)
    }
    boxes(tasks(6).desiredResult).zip(expected).foreach { (actual, wanted) =>
      Seq(actual._1 - wanted._1, actual._2 - wanted._2, actual._3 - wanted._3, actual._4 - wanted._4)
        .foreach(delta => assert(math.abs(delta) < 1e-6, clues(actual, wanted)))
    }
    assertEquals(boxes(tasks(2).desiredResult).map(box => math.round(box._3)).distinct, Seq(0L))
  }

  test("all reference solutions also pass after conversion to Snap blocks") {
    Future.traverse(tasks.zip(solutions)) { (task, source) =>
      grade(task.gradingElements, answer(task, source).toSnapScalaModel).map { results =>
        results.foreach(result => assert(result.gradingStatus.isCorrect, clues(task.elementId, result.grader, result.gradingStatus)))
      }
    }
  }

  test("all reference solutions pass as structured Java programs using the shared interpreter") {
    Future.traverse(tasks.zip(solutions)) { (task, source) =>
      val java = answer(task, source).toJavaState
      grade(task.gradingElements, java).map { results =>
        results.foreach(result => assert(result.gradingStatus.isCorrect, clues(task.elementId, java, result.grader, result.gradingStatus)))
      }
    }
  }

  test("previews and grading share the static BeExpression drawing for all languages") {
    val python = answer(tasks(6), oriented)
    val expected = python.toBeExpression.turtleCommandExecutionInfo.completedCommands
    Seq[ProgrammingState](python, python.toSnapScalaModel, python.toJavaState).foreach { source =>
      assertEquals(it.evadid.vm.analysis.ProgramAnalysis.of(source).drawing, Right(expected), source.associatedLanguage.name)
    }
  }

  test("correct geometry alone cannot bypass the requested structure") {
    val examples = Seq(tasks(1) -> square, tasks(2) -> withFunction, tasks(3) -> withFunction.replace("quadrat", "anderer_name"),
      tasks(4) -> increasing.replace("distanz", "andere_laenge"))
    Future.traverse(examples) { (task, code) =>
      grade(task.gradingElements, answer(task, code)).map { results =>
        assert(results.head.gradingStatus.isCorrect, clues(task.elementId, results.head.gradingStatus))
        assert(results.tail.exists(!_.gradingStatus.isCorrect), task.elementId)
      }
    }
  }

  test("palettes progressively enable loops, custom blocks and variables, with Snap, Python and Java") {
    tasks.zipWithIndex.foreach { (task, index) =>
      assertEquals(task.exerciseConfig.allowedEditorLanguages, Seq(SnapLanguage, Python, Java))
      val tabs = SnapCodeEditorConfig.forPalette(task.exerciseConfig.availablePalette).libraryTabs
      assertEquals(tabs.size, 1)
      assertEquals(tabs.head.includeMakeBlockButton, index >= 3)
      assertEquals(tabs.head.includeVariableControls, index >= 4)
      val selectors = tabs.head.selectableElements.map(_.id)
      assertEquals(selectors.contains("doRepeat"), index >= 1)
      if index == 0 then assertEquals(selectors, Seq("receiveGo", "forward", "turn"))
    }
  }

  // Java section: reference solutions replace the task stubs of the starting programs.
  private def javaTask(name: String) = workbook.allContainedInteractionsById(s"2026GdP1-java-$name") match {
    case task: ProgrammingExerciseFullJava => task
    case other => fail(s"Unexpected Java task: $other")
  }
  private def solved(program: String, stubs: (String, String)*): String = stubs.foldLeft(program) { case (source, (stub, body)) =>
    assert(source.contains(stub), stub); source.replace(stub, body)
  }
  private val swapStub = "static void tausche(List<Integer> liste, int i, int j) {\n    }"
  private val swapSolution = solved(CreateGdp1Workbook.swapProgram, swapStub ->
    "static void tausche(List<Integer> liste, int i, int j) {\n        int merke = liste.get(i);\n        liste.set(i, liste.get(j));\n        liste.set(j, merke);\n    }")
  private val bubbleStub = "static void bubbleSort(List<Integer> liste) {\n    }"
  private val bubbleLoop =
    """static void bubbleSort(List<Integer> liste) {
      |        for (int durchgang = 0; durchgang < liste.size(); durchgang++) {
      |            for (int i = 0; i < liste.size() - 1 - durchgang; i++) {
      |                if (liste.get(i) > liste.get(i + 1)) {
      |                    tausche(liste, i, i + 1);
      |                }
      |            }
      |        }
      |    }""".stripMargin
  private val bubbleSolution = solved(CreateGdp1Workbook.bubbleProgram, bubbleStub -> bubbleLoop)
  private val fitsBody =
    """static boolean passt(List<Integer> feld, int zeile, int spalte, int zahl) {
      |        for (int k = 0; k < 9; k++) {
      |            if (getFeld(feld, zeile, k) == zahl || getFeld(feld, k, spalte) == zahl) {
      |                return false;
      |            }
      |        }
      |        int startZeile = zeile - zeile % 3;
      |        int startSpalte = spalte - spalte % 3;
      |        for (int z = startZeile; z < startZeile + 3; z++) {
      |            for (int s = startSpalte; s < startSpalte + 3; s++) {
      |                if (getFeld(feld, z, s) == zahl) {
      |                    return false;
      |                }
      |            }
      |        }
      |        return true;
      |    }""".stripMargin
  private val solveBody =
    """static boolean loese(List<Integer> feld) {
      |        for (int z = 0; z < 9; z++) {
      |            for (int s = 0; s < 9; s++) {
      |                if (getFeld(feld, z, s) == 0) {
      |                    for (int zahl = 1; zahl <= 9; zahl++) {
      |                        if (passt(feld, z, s, zahl)) {
      |                            setzeFeld(feld, z, s, zahl);
      |                            if (loese(feld)) {
      |                                return true;
      |                            }
      |                            entferneFeld(feld, z, s);
      |                        }
      |                    }
      |                    return false;
      |                }
      |            }
      |        }
      |        return true;
      |    }""".stripMargin
  private val fitsStub = "static boolean passt(List<Integer> feld, int zeile, int spalte, int zahl) {\n        return false;\n    }"
  private val solveStub = "static boolean loese(List<Integer> feld) {\n        return false;\n    }"
  private val sudokuSolution = solved(CreateGdp1Workbook.sudokuProgram, fitsStub -> fitsBody, solveStub -> solveBody)

  private def entryKey(grader: WorkbookInteractionGrader[?, ?]): String =
    grader.asInstanceOf[ProgramDataTestGrader].publicDescription.entryKey
  /** The tests of `task` (those `selected`) that `source` fails. */
  private def failedTests(task: ProgrammingExerciseFullJava, source: String, selected: String => Boolean = _ => true): Future[Seq[String]] =
    grade(task.gradingElements.filter(grader => selected(entryKey(grader))), ProgrammingStateInternalRepresentation.fromRaw(source, Java)).map { results =>
      results.foreach(result => assert(result.gradingStatus.isCorrect || result.gradingStatus == GradingStatus.Incorrect,
        clues(task.elementId, result.grader, result.gradingStatus, result.feedbackInformation)))
      results.filterNot(_.gradingStatus.isCorrect).map(result => entryKey(result.grader))
    }

  test("Java section: reference solutions pass every unit test, as structured and (one of them) as raw Java") {
    val cases = Seq("swap" -> swapSolution, "bubble" -> bubbleSolution, "sudoku" -> sudokuSolution)
    Future.traverse(cases)((name, source) => failedTests(javaTask(name), source).map(failed => assertEquals(failed, Nil, name))).flatMap { _ =>
      // Raw Java reaches the graders through the same structured conversion for every task.
      grade(javaTask("swap").gradingElements, ProgrammingState.fromRaw(swapSolution, Java))
        .map(results => assert(results.forall(_.gradingStatus.isCorrect)))
    }
  }

  test("Java section: starting programs fail with explanations instead of execution errors") {
    Future.traverse(Seq("swap", "bubble", "sudoku")) { name =>
      val task = javaTask(name)
      grade(task.gradingElements, task.startingProgram)
        .map { results =>
          assert(results.exists(_ .gradingStatus == GradingStatus.Incorrect), name)
          assert(results.forall(result => result.gradingStatus.isCorrect || result.feedbackInformation.nonEmpty), name)
        }
    }
  }

  test("Java section: typical wrong solutions are caught by the intended tests") {
    // Removing and inserting values moves them without changing a position: the right list, but not by swapping.
    val forgetful = solved(CreateGdp1Workbook.swapProgram, swapStub ->
      "static void tausche(List<Integer> liste, int i, int j) {\n        liste.set(i, liste.get(j));\n        liste.set(j, liste.get(i));\n    }")
    val selectionSort = solved(CreateGdp1Workbook.bubbleProgram, bubbleStub ->
      """static void bubbleSort(List<Integer> liste) {
        |        for (int i = 0; i < liste.size(); i++) {
        |            int kleinste = i;
        |            for (int j = i + 1; j < liste.size(); j++) {
        |                if (liste.get(j) < liste.get(kleinste)) {
        |                    kleinste = j;
        |                }
        |            }
        |            if (kleinste != i) {
        |                tausche(liste, i, kleinste);
        |            }
        |        }
        |    }""".stripMargin)
    val noBlock = solved(CreateGdp1Workbook.sudokuProgram, fitsStub -> fitsBody.replace("getFeld(feld, z, s) == zahl", "false"), solveStub -> solveBody)
    val noUndo = solved(CreateGdp1Workbook.sudokuProgram, fitsStub -> fitsBody, solveStub -> solveBody.replace("entferneFeld(feld, z, s);", ""))
    for {
      forgetfulFailures <- failedTests(javaTask("swap"), forgetful)
      bubbleFailures <- failedTests(javaTask("bubble"), selectionSort)
      // A solver with a broken `passt` backtracks for long; only the fit tests are needed here.
      blockFailures <- failedTests(javaTask("sudoku"), noBlock, _.startsWith("testfits"))
      undoFailures <- failedTests(javaTask("sudoku"), noUndo)
    } yield {
      assert(forgetfulFailures.contains("testswapmiddle"))
      assert(bubbleFailures.contains("testbubblemethod"), bubbleFailures)
      assert(Set("testfitsblock", "testfitsotherblock").subsetOf(blockFailures.toSet), blockFailures)
      assertEquals(undoFailures, Seq("testsolveimpossible"))
    }
  }

  test("Java section: exercises show their data and instruction beside the editor") {
    assertEquals(Seq("swap", "bubble", "sudoku").map(javaTask(_).dataView),
      Seq(Some(CreateGdp1Workbook.swapView), Some(CreateGdp1Workbook.bubbleView), Some(CreateGdp1Workbook.sudokuView)))
    assert(Seq("swap", "bubble", "sudoku").forall(javaTask(_).instructionText.nonEmpty))
  }

  private val sortTask = workbook.allContainedInteractionsById("2026GdP1-sort") match {
    case task: SortListExercise => task
    case other => fail(s"Unexpected sort task: $other")
  }
  private val selectionSort =
    """def sortiere(liste: list[int]):
      |    n = len(liste)
      |    for i in range(n):
      |        kleinste = i
      |        for j in range(i + 1, n):
      |            if liste[j] < liste[kleinste]:
      |                kleinste = j
      |        if kleinste != i:
      |            merke = liste[i]
      |            liste[i] = liste[kleinste]
      |            liste[kleinste] = merke
      |
      |sortiere([5, 1, 4, 2, 8])
      |""".stripMargin

  private def sortResults(state: ProgrammingState) = grade(sortTask.gradingElements, state)

  test("sort exercise: a swap-based solution passes every generated test in Python and after conversion to Java and Snap") {
    assertEquals(sortTask.sortTests.size, SortListExercise.defaultTestLists.size)
    assertEquals(sortTask.allowedLanguages, Seq(SnapLanguage, Python, Java))
    val python = ProgrammingStateInternalRepresentation.fromRaw(selectionSort, Python)
    val blocks = ProgrammingState.fromRaw(python.toSnapXml, SnapLanguage)
    for {
      inPython <- sortResults(python)
      inJava <- sortResults(python.toJavaState)
      inSnap <- sortResults(blocks)
    } yield {
      assert(inPython.forall(_.gradingStatus.isCorrect), inPython.map(r => (r.grader, r.gradingStatus, r.feedbackInformation)))
      assert(inJava.forall(_.gradingStatus.isCorrect), python.toJavaState.toString)
      assert(inSnap.forall(_.gradingStatus.isCorrect), inSnap.map(r => (r.gradingStatus, r.feedbackInformation)))
    }
  }

  test("sort exercise: the starting program fails and shifting values instead of swapping breaks the swaps-only rule") {
    val bySet = """def sortiere(liste: list[int]):
                  |    for i in range(1, len(liste)):
                  |        wert = liste[i]
                  |        j = i - 1
                  |        while j >= 0 and liste[j] > wert:
                  |            liste[j + 1] = liste[j]
                  |            j = j - 1
                  |        liste[j + 1] = wert
                  |""".stripMargin
    for {
      start <- sortResults(ProgrammingStateInternalRepresentation.fromRaw(sortTask.initProgram.toString, Python))
      set <- sortResults(ProgrammingStateInternalRepresentation.fromRaw(bySet, Python))
    } yield {
      assert(start.exists(!_.gradingStatus.isCorrect))
      val unsorted = set.find(_.grader.asInstanceOf[ProgramDataTestGrader].publicDescriptionArguments("list") == "[5, 1, 4, 2, 8]").get
      assertEquals(unsorted.gradingStatus, GradingStatus.Incorrect)
      assert(unsorted.feedbackInformation.get.toString.contains("Vertauschen"), unsorted.feedbackInformation)
    }
  }

  test("catalogue identity and reflection grading are configured") {
    assertEquals(workbook.workbookId, "2026GdP1")
    val entry = DigitalWorkbookCatalog.entries.find(_.id == "2026GdP1").get
    assertEquals(entry.native.get.page, "2026GdP1")
    val reflection = workbook.allContainedInteractionsById.values.collectFirst { case text: TextInputWithScaffoldingAndGrading => text }.get
    assertEquals(reflection.contentGrading.size, 1)
    assert(reflection.contentScaffolding.nonEmpty)
  }

  test("structure grading results round-trip through InteractionHistoryJson") {
    val task = tasks(3)
    grade(task.gradingElements, answer(task, withFunction)).map { results =>
      val history = InteractionHistory.empty(TurtleRecreateShapeInteractionFormat).addGradings(results)
      val envelope = InteractionHistoryJson.fromHistory(TurtleRecreateShapeInteractionFormat, history)
      val restored = read[InteractionHistoryJson](write(envelope))
      assertEquals(restored, envelope)
      assertEquals(restored.typedAs(TurtleRecreateShapeInteractionFormat), history)
    }
  }
}
