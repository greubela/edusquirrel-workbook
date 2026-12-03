package it.evadid.homepage.workbook.content

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.user.User
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.homepage.control.model.FullInfo
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading
import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading.ContentForLlmInteraction
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.*
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateInternalRepresentation, ProgrammingStateSnapScalaModel}
import it.evadid.workbook.interactions.programming.state.snap.{PaletteLayout, ProgrammingEditorPalette}
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{DataExpectation, ExerciseDataView, ListOperation, ProgramDataTestGrader, ProgrammingExerciseFullJava, SortListExercise, SortingMethod}
import it.evadid.vm.test.ProgrammingTestSuite
import it.evadid.vm.simulation.data.{ProgramArgument, SudokuGrid}

/** Progressive practice: explicit commands, loops, functions, then parameters. */
case class CreateGdp1Workbook(override val fullInfo: FullInfo) extends WorkbookFactory {
  override val workbookId = "2026GdP1"
  override val languages: LanguageConfig = LanguageConfig(Seq(German, English), availableProgrammingLanguages = Seq(SnapLanguage, Python, Java))
  private def key(name: String) = s"2026gdp1/$name"
  private def content(name: String) = LanguageMapContentId(key(name))
  private val movement = Seq("receiveGo", "forward", "turn")
  private val beginner = Seq("receiveGo", "forward", "turn", "up", "down", "doRepeat", "doIfElse", "reportVariadicSum", "reportDifference", "reportVariadicProduct", "reportVariadicEquals")

  private def palette(selectors: Seq[String], functions: Boolean = false, variables: Boolean = false) =
    ProgrammingEditorPalette.Custom(PaletteLayout.Mixed(selectors, functions, variables))

  private def task(number: Int, target: TurtleGraphic, available: ProgrammingEditorPalette,
      requirements: Seq[(ProgramStructureRequirement, String)]): WorkbookElement = {
    val id = s"$workbookId-task-$number"
    val tests = requirements.zipWithIndex.map { case ((requirement, description), index) =>
      ProgramStructureGrader(requirement, s"$id-structure-$index", content(description))
    }
    container(key(s"task${number}Title"), Seq(
      contentDisplay(key(s"task${number}Instruction")),
      TurtleRecreateShapeInteraction(id, ProgrammingStateSnapScalaModel.empty, target,
        customExerciseConfig = Some(RecreateTurtleDidacticConfig(Seq(SnapLanguage, Python, Java), available, MaxCommandUsage.noBounds)),
        structureTests = tests, instructionText = Some(content(s"task${number}Instruction")))))
  }

  import ProgramStructureRequirement.*
  private val repetition = UsesLoop -> "testLoop"
  private val noFunctions = NoFunctions -> "testNoFunctions"
  private val squareFunction = DefinesFunction("quadrat") -> "testSquareFunction"

  override lazy val createWorkbook: Workbook = workbook(key("title"), Seq(
    section(s"$workbookId-overview", key("section0Title"), Seq(contentDisplay(key("overview")))),
    section(s"$workbookId-introduction", key("section1Title"), Seq(
      contentDisplay(key("turtleIntroduction")),
      task(1, CreateGdp1Workbook.square, palette(movement), Seq(NoLoops -> "testNoLoops", noFunctions, OnlyCommands(Seq("forward", "right")) -> "testOnlyCommands")),
      contentDisplay(key("loopIntroduction")),
      task(2, CreateGdp1Workbook.square, palette(movement :+ "doRepeat"), Seq(repetition, noFunctions)),
      contentDisplay(key("nestedLoopsIntroduction")),
      task(3, CreateGdp1Workbook.row(Seq.fill(5)(100)), palette(beginner), Seq(repetition, noFunctions)),
      contentDisplay(key("functionIntroduction")),
      task(4, CreateGdp1Workbook.row(Seq.fill(5)(100)), palette(beginner, functions = true), Seq(repetition, squareFunction)),
      container(key("reflectionTitle"), Seq(TextInputWithScaffoldingAndGrading(s"$workbookId-reflection", content("reflectionInstruction"),
        contentScaffolding = Some(ContentForLlmInteraction(content("reflectionScaffolding"), Map.empty)),
        contentGrading = Seq(ContentForLlmInteraction(content("reflectionGrading"), Map.empty)))))
    )),
    section(s"$workbookId-parameters", key("section2Title"), Seq(
      contentDisplay(key("parameterIntroduction")),
      task(5, CreateGdp1Workbook.row(Seq(100, 200, 300, 400, 500)), palette(beginner ++ Seq("doSetVar", "doChangeVar", "doFor"), functions = true, variables = true),
        Seq(repetition, DefinesFunction("quadrat", Seq("distanz")) -> "testDistanceParameter")),
      contentDisplay(key("alternationIntroduction")),
      task(6, CreateGdp1Workbook.row(Seq(100, 200, 100, 200, 100)), palette(beginner ++ Seq("doSetVar", "doChangeVar", "doFor"), functions = true, variables = true),
        Seq(repetition, DefinesFunction("quadrat", Seq("distanz")) -> "testDistanceParameter")),
      contentDisplay(key("orientationIntroduction")),
      task(7, CreateGdp1Workbook.row(Seq(100, 200, 100, 200, 100), Set(2)), palette(beginner ++ Seq("doSetVar", "doChangeVar", "doFor"), functions = true, variables = true),
        Seq(repetition, DefinesFunction("quadrat", Seq("distanz")) -> "testDistanceParameter"))
    )),
    section(s"$workbookId-java", key("section3Title"), Seq(
      contentDisplay(key("javaIntroduction")),
      javaTask("swap", CreateGdp1Workbook.swapProgram, CreateGdp1Workbook.swapView, CreateGdp1Workbook.swapTests),
      contentDisplay(key("bubbleIntroduction")),
      javaTask("bubble", CreateGdp1Workbook.bubbleProgram, CreateGdp1Workbook.bubbleView, CreateGdp1Workbook.bubbleTests),
      contentDisplay(key("sudokuIntroduction")),
      javaTask("sudoku", CreateGdp1Workbook.sudokuProgram, CreateGdp1Workbook.sudokuView, CreateGdp1Workbook.sudokuTests),
      contentDisplay(key("sortIntroduction")),
      container(key("sortTitle"), Seq(
        contentDisplay(key("sortInstruction")),
        SortListExercise(s"$workbookId-sort", ProgrammingStateInternalRepresentation.fromRaw(CreateGdp1Workbook.sortProgram, Python), "sortiere",
          method = SortingMethod.SwapsOnly, allowedLanguages = Seq(SnapLanguage, Python, Java), instructionText = Some(content("sortInstruction")))))
    ))), User.AndreGreubel)

  /** A full Java exercise whose unit tests run on the shared interpreter, calling a method with a list. */
  private def javaTask(name: String, program: String, view: ExerciseDataView,
      tests: Seq[CreateGdp1Workbook.DataTest]): WorkbookElement = {
    val id = s"$workbookId-java-$name"
    val graders = tests.zipWithIndex.map { case (test, index) =>
      ProgramDataTestGrader(s"$id-test-$index", content(test.description), test.function, test.arguments, test.expectations)
    }
    container(key(s"${name}Title"), Seq(
      contentDisplay(key(s"${name}Instruction")),
      ProgrammingExerciseFullJava(id, Some(ProgrammingTestSuite(graders.toList)), ProgrammingState.fromRaw(program, Java),
        hintTask = Some(content(s"${name}Instruction")), instructionText = Some(content(s"${name}Instruction")), dataView = Some(view))))
  }
}

object CreateGdp1Workbook {
  import TurtleCommand.*
  /** The turtle starts at the shared line facing right, as in Snap and Python. Right turns
    * draw a square hanging below that line; mirrored turns place it above the line.
    */
  private def squareCommands(side: Int, above: Boolean = false): Seq[TurtleCommand[Double]] =
    Seq.fill(4)(Seq(Forward(side.toDouble), Right(if above then -90.0 else 90.0))).flatten
  private[content] val square: TurtleGraphic = TurtleGraphic(squareCommands(100))

  /** A horizontal row whose squares share their top or bottom edge line. Gaps are measured
    * between neighboring square edges; pen-up travel is not graded as a stroke.
    */
  private[content] def row(sides: Seq[Int], above: Set[Int] = Set.empty): TurtleGraphic = TurtleGraphic(
    sides.zipWithIndex.flatMap { (side, index) =>
      squareCommands(side, above(index)) ++ Option.when(index < sides.size - 1)(Seq(
        PenUp, Forward(side + 100.0), PenDown)).toSeq.flatten
    })

  // Java section: each method receives the list (a sudoku as the list of its 81 cells, row by row) it works on.

  final case class DataTest(description: String, function: String, arguments: Seq[ProgramArgument], expectations: Seq[DataExpectation])

  private val listImports = "import java.util.ArrayList;\nimport java.util.List;\n"

  private[content] val swapProgram: String =
    s"""${listImports}
       |public class Main {
       |    // Deine Aufgabe: Vertausche die Werte an den Positionen i und j der Liste.
       |    static void tausche(List<Integer> liste, int i, int j) {
       |    }
       |
       |    public static void main(String[] args) {
       |        List<Integer> liste = new ArrayList<>(List.of(4, 8, 15, 16, 23));
       |        tausche(liste, 0, 1);
       |        System.out.println(liste);
       |    }
       |}
       |""".stripMargin

  private[content] val bubbleProgram: String =
    s"""${listImports}
       |public class Main {
       |    // Vorgegeben: vertauscht die Werte an den Positionen i und j
       |    static void tausche(List<Integer> liste, int i, int j) {
       |        int gemerkt = liste.get(i);
       |        liste.set(i, liste.get(j));
       |        liste.set(j, gemerkt);
       |    }
       |
       |    // Deine Aufgabe: Sortiere die Liste aufsteigend mit Bubble Sort.
       |    static void bubbleSort(List<Integer> liste) {
       |    }
       |
       |    public static void main(String[] args) {
       |        List<Integer> liste = new ArrayList<>(List.of(7, 3, 9, 1, 5));
       |        bubbleSort(liste);
       |        System.out.println(liste);
       |    }
       |}
       |""".stripMargin

  private[content] val sudokuProgram: String =
    s"""${listImports}import java.util.Collections;
       |
       |public class Main {
       |    // Vorgegeben: Zugriff auf das Sudoku, die Liste seiner 81 Felder Zeile für Zeile
       |    // (Zeilen und Spalten 0 bis 8, 0 = leeres Feld)
       |    static int getFeld(List<Integer> feld, int zeile, int spalte) {
       |        return feld.get(zeile * 9 + spalte);
       |    }
       |
       |    static void setzeFeld(List<Integer> feld, int zeile, int spalte, int zahl) {
       |        feld.set(zeile * 9 + spalte, zahl);
       |    }
       |
       |    static void entferneFeld(List<Integer> feld, int zeile, int spalte) {
       |        feld.set(zeile * 9 + spalte, 0);
       |    }
       |
       |    // Deine Aufgabe 1: Darf zahl in dieses Feld, ohne Zeile, Spalte oder 3x3-Block zu verletzen?
       |    static boolean passt(List<Integer> feld, int zeile, int spalte, int zahl) {
       |        return false;
       |    }
       |
       |    // Deine Aufgabe 2: Fülle alle leeren Felder (Backtracking); true, wenn das gelingt.
       |    static boolean loese(List<Integer> feld) {
       |        return false;
       |    }
       |
       |    public static void main(String[] args) {
       |        // Ein leeres Sudoku: 81 Felder mit 0
       |        List<Integer> feld = new ArrayList<>(Collections.nCopies(81, 0));
       |        System.out.println(loese(feld));
       |    }
       |}
       |""".stripMargin

  private[content] val sortProgram: String =
    """def sortiere(liste: list[int]):
      |    # liste[i], liste[i] = wert und len(liste) stehen zur Verfügung;
      |    # vertausche zwei Werte mit einer Hilfsvariable.
      |    pass
      |
      |sortiere([5, 1, 4, 2, 8])
      |""".stripMargin

  import DataExpectation.*
  private def list(values: Int*) = ProgramArgument.NumberList(values)
  private def number(value: Int) = ProgramArgument.Number(value)
  private def sortedTest(description: String, values: Int*) =
    DataTest(description, "bubbleSort", Seq(list(values *)), Seq(ListEquals(values.sorted)))

  private[content] val swapView = ExerciseDataView.NumberList("tausche", Seq(list(4, 8, 15, 16, 23), number(0), number(1)))
  private[content] val bubbleView = ExerciseDataView.NumberList("bubbleSort", Seq(list(7, 3, 9, 1, 5)))
  private[content] val sudokuView = ExerciseDataView.Sudoku("loese", Seq(ProgramArgument.NumberList(SudokuGrid.default.cells)))

  private[content] val swapTests: Seq[DataTest] = Seq(
    DataTest("testSwapMiddle", "tausche", Seq(list(4, 8, 15, 16, 23), number(1), number(3)), Seq(ListEquals(Seq(4, 16, 15, 8, 23)))),
    DataTest("testSwapEnds", "tausche", Seq(list(4, 8, 15, 16, 23), number(0), number(4)), Seq(ListEquals(Seq(23, 8, 15, 16, 4)))),
    DataTest("testSwapSame", "tausche", Seq(list(4, 8, 15, 16, 23), number(2), number(2)), Seq(ListEquals(Seq(4, 8, 15, 16, 23)))),
    DataTest("testSwapOwnCode", "tausche", Seq(list(1, 2), number(0), number(1)), Seq(UsesListOperation(ListOperation.Set),
      OnlySwapChanges)))

  private[content] val bubbleTests: Seq[DataTest] = Seq(
    sortedTest("testBubbleExample", 7, 3, 9, 1, 5),
    sortedTest("testBubbleDescending", 6, 5, 4, 3, 2, 1),
    sortedTest("testBubbleDuplicates", 3, 1, 3, 2, 1),
    DataTest("testBubbleSorted", "bubbleSort", Seq(list(1, 2, 3, 4)), Seq(ListEquals(Seq(1, 2, 3, 4)), SwapCount(0))),
    DataTest("testBubbleShort", "bubbleSort", Seq(list(42)), Seq(ListEquals(Seq(42)))),
    DataTest("testBubbleMethod", "bubbleSort", Seq(list(5, 1, 4, 2, 8)), Seq(ListEquals(Seq(1, 2, 4, 5, 8)),
      OnlyAdjacentSwaps, SwapCount(ProgramDataTestGrader.inversions(Seq(5, 1, 4, 2, 8))))))

  private def grid(sudoku: SudokuGrid) = ProgramArgument.NumberList(sudoku.cells)

  /** Sparse grid for `passt`: 4 at (0,0), 2 at (0,4), 9 at (3,3), 7 at (4,0), 3 at (6,6). */
  private val checkGrid = grid(SudokuGrid.parse(
    "4...2....", ".........", ".........", "...9.....", "7........", ".........", "......3..", ".........", "........."))

  /** A classic solution with 17 cells removed. */
  private val mediumSudoku = grid(SudokuGrid.parse(
    "5.467.91.", "672.95.48", ".98342.67", "8597.1423", "42.853.91", "7139.48.6", "96.537.84", "2874.9635", ".45.86179"))

  /** 5 fits at (0,0), but (8,8) needs 9, which its column already holds: a solver must place, fail and remove again. */
  private val unsolvableSudoku = grid(SudokuGrid.parse(
    ".34678912", "672195348", "198342567", "859761423", "426853791", "713924856", "961537284", "287419639", "34528617."))

  private[content] val sudokuTests: Seq[DataTest] = Seq(
    DataTest("testFitsRow", "passt", Seq(checkGrid, number(4), number(4), number(7)), Seq(Returns(false))),
    DataTest("testFitsColumn", "passt", Seq(checkGrid, number(4), number(4), number(2)), Seq(Returns(false))),
    DataTest("testFitsBlock", "passt", Seq(checkGrid, number(4), number(4), number(9)), Seq(Returns(false))),
    DataTest("testFitsOtherBlock", "passt", Seq(checkGrid, number(7), number(8), number(3)), Seq(Returns(false))),
    DataTest("testFitsFree", "passt", Seq(checkGrid, number(4), number(4), number(4)), Seq(Returns(true))),
    DataTest("testSolveExample", "loese", Seq(grid(SudokuGrid.default)), Seq(Returns(true), SudokuSolved)),
    DataTest("testSolveMedium", "loese", Seq(mediumSudoku), Seq(Returns(true), SudokuSolved)),
    DataTest("testSolveImpossible", "loese", Seq(unsolvableSudoku), Seq(Returns(false), SudokuUnchanged)))
}
