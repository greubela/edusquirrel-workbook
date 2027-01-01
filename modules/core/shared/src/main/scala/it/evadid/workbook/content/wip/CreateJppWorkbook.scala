package it.evadid.workbook.content.wip

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.{ElementId, WorkbookId}
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.elements.display.{CollapsibleInstructionElement, ContentDisplay}
import it.evadid.workbook.elements.structure.{ExerciseContainer, Workbook, WorkbookSection}
import it.evadid.workbook.interactions.programming.{ExercisePreviews, ProgrammingEditorConfig, ProgrammingExercise, ProgrammingExerciseStage, ProgrammingGraders}
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.session.user.User

/** Programming exercises of the University of Würzburg's former submission system PABS, each a section with one program
  * that grows in stages ([programming exercise stages](docs/architecture/programming-exercise-stages.md)). Every
  * program can be written in Java or Python; the texts name a function in both spellings (`maxPosition`,
  * `max_position`), the tests by its Python name.
  */
case class CreateJppWorkbook() extends WorkbookFactory {
  import CreateJppWorkbook.*

  override val workbookId: WorkbookId = WorkbookId("workbookJpp")

  override def createWorkbook: Workbook = workbook(key("title"), List(introduction, listTools), User.AndreGreubel)

  private def introduction: WorkbookSection = WorkbookSection.titled(ElementId("jpp-introduction"), key("introTitle"), List(
    ContentDisplay.text(ElementId("jpp-introduction-text"), key("introText"))))

  private def listTools: WorkbookSection = {
    def task(name: String, stage: ProgrammingExerciseStage, hint: Boolean = false) =
      ExerciseContainer(ElementId(s"jpp-lists-$name-box"), key(s"lists${name.capitalize}Title"),
        ContentDisplay.text(ElementId(s"jpp-lists-$name"), stage.instructionText) +:
          Option.when(hint)(CollapsibleInstructionElement(ElementId(s"jpp-lists-$name-hint"), key("hintTitle"), key(s"lists${name.capitalize}Hint"))).toList :+ stage)

    WorkbookSection.titled(ElementId("jpp-lists"), key("listsTitle"), List(
      ContentDisplay.text(ElementId("jpp-lists-intro"), key("listsIntro")),
      task("sum", sumStage),
      task("maximum", maximumStage),
      task("range", rangeStage),
      ContentDisplay.text(ElementId("jpp-lists-sort-idea"), key("listsSortIdea")),
      task("sort", sortStage, hint = true)))
  }
}

object CreateJppWorkbook {
  private val key = LanguageMapContentId.inGroup("jppWorkbook")

  /** With lists and the class `Main`, as Java's writer writes them: the editor marks arrays and another class name as
    * written otherwise in every line.
    */
  val listToolsProgram: String =
    """import java.util.ArrayList;
      |import java.util.List;
      |
      |public class Main {
      |    public static int total(List<Integer> values) {
      |        return 0;
      |    }
      |
      |    public static double average(List<Integer> values) {
      |        return 0.0;
      |    }
      |
      |    public static int maxPosition(List<Integer> values) {
      |        return 0;
      |    }
      |
      |    public static int maximum(List<Integer> values) {
      |        return 0;
      |    }
      |
      |    public static int maxPositionUpTo(List<Integer> values, int end) {
      |        return 0;
      |    }
      |
      |    public static List<Integer> sortValues(List<Integer> values) {
      |        return values;
      |    }
      |
      |    public static void main(String[] args) {
      |        List<Integer> values = new ArrayList<>(List.of(5, 3, 4, 2, 7, 6));
      |        System.out.println(total(values));
      |    }
      |}
      |""".stripMargin

  /** A test that `function` returns each case's second value for its arguments, both as Python writes them. */
  private def returns(id: String, function: String, cases: (String, String)*): ProgrammingUnitTestGrader =
    ProgrammingUnitTestGrader(s"jpp-$id", s"assert [run_function(\"$function\", arguments)[\"value\"] for arguments in " +
      s"[${cases.map(_._1).mkString(", ")}]] == [${cases.map(_._2).mkString(", ")}]",
      publicDescription = Some(key(s"test${id.split('-').map(_.capitalize).mkString}")), sharedProgram = true)

  private val sumTests = Seq(
    returns("lists-total", "total", "[[4, 5, 3, 6, 2, 1]]" -> "21", "[[7]]" -> "7", "[[-4, 4, -1]]" -> "-1", "[[]]" -> "0"),
    returns("lists-average", "average", "[[4, 5, 3, 6, 2, 1]]" -> "3.5", "[[2, 3]]" -> "2.5", "[[-1, -2]]" -> "-1.5", "[[]]" -> "0"))
  private val maximumTests = Seq(
    returns("lists-max-position", "max_position", "[[4, 5, 3, 6, 2, 1]]" -> "3", "[[9, 1]]" -> "0", "[[1, 9]]" -> "1", "[[3, 8, 8]]" -> "1"),
    returns("lists-maximum", "maximum", "[[4, 5, 3, 6, 2, 1]]" -> "6", "[[-4, -2, -9]]" -> "-2"))
  private val rangeTests = Seq(returns("lists-max-position-up-to", "max_position_up_to",
    "[[4, 5, 3, 6, 2, 1], 2]" -> "1", "[[4, 5, 3, 6, 2, 1], 3]" -> "3", "[[4, 5, 3, 6, 2, 1], 0]" -> "0"))
  private val sortTests = Seq(
    returns("lists-sort", "sort_values", "[[4, 5, 3, 6, 2, 1]]" -> "[1, 2, 3, 4, 5, 6]", "[[5, 3, 4, 2, 7, 9]]" -> "[2, 3, 4, 5, 7, 9]"),
    returns("lists-sort-special", "sort_values", "[[]]" -> "[]", "[[3]]" -> "[3]", "[[2, 1, 2]]" -> "[1, 2, 2]", "[[0, -5, 3]]" -> "[-5, 0, 3]"))

  private val javaOrPython: ProgrammingEditorConfig =
    ProgrammingEditorConfig(allowedLanguages = Seq(Java, Python), allowedDependencies = Seq(KnownDependencies.system))

  private lazy val listToolsExercise: ProgrammingExercise = {
    val console = Seq(ExercisePreviews.console)
    ProgrammingExercise(ElementId("program-jpp-list-tools"), ProgrammingState.fromRaw(listToolsProgram, Java), javaOrPython,
      ProgrammingGraders(sumTests ++ maximumTests ++ rangeTests ++ sortTests), previews = ExercisePreviews.Listed(console, console))
  }

  /** A stage with the tests of the stages before it, which it builds on. */
  private def stage(name: String, tests: Seq[ProgrammingUnitTestGrader]*): ProgrammingExerciseStage =
    ProgrammingExerciseStage(ElementId(s"jpp-lists-$name-stage"), listToolsExercise, key(s"lists${name.capitalize}Task"), tests.flatten.map(_.testId))

  private lazy val sumStage = stage("sum", sumTests)
  private lazy val maximumStage = stage("maximum", sumTests, maximumTests)
  private lazy val rangeStage = stage("range", sumTests, maximumTests, rangeTests)
  private lazy val sortStage = stage("sort", sumTests, maximumTests, rangeTests, sortTests)
}
