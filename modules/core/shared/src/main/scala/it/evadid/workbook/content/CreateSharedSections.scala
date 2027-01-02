package it.evadid.workbook.content

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleGraphic}
import it.evadid.vm.execution.{ProgramEntry, ProgramValue}
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.workbook.abstractions.grading.GradingImportance.{HIDDEN_TEST, REQUIRED_TEST}
import it.evadid.workbook.abstractions.grading.{AcceptedAnswer, GradingImportance}
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.structure.ExerciseContainer
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{LineMatching, RecreateShapeGrader, ShapeComparison, ShapeTarget}
import it.evadid.workbook.interactions.programming.{ProgrammingExercise, ProgrammingGraders, ProgrammingTestGrader}
import it.evadid.workbook.interactions.table.{AnswerTableInteraction, EditableTableCell}

/** Exercises that several workbooks contain, built once. Each is an [[ExerciseContainer]] a workbook puts into one of its
  * sections, which numbers it. Their texts are the language-map group `sharedSections`, in every human language of the
  * workbooks that contain them.
  *
  * An exercise has the same element IDs in every workbook: IDs are unique within a workbook, and answers are stored per
  * workbook. The Koch exercises come from the Monks workbook, whose saved answers their `monks-` IDs identify.
  */
object CreateSharedSections {

  private val key = LanguageMapContentId.inGroup("sharedSections")

  private def text(id: String, name: String): ContentDisplay = ContentDisplay.text(ElementId(id), key(name))

  /** The Koch curve explained for the depths 0 to 2, each with its picture, and a table of its segments up to depth 3. */
  lazy val kochCurve: ExerciseContainer = ExerciseContainer(ElementId("koch-curve"), key("kochCurveTitle"),
    (0 to 2).toList.flatMap(depth => List(
      text(s"koch-$depth-explanation", "kochExplain" + depth), text("monks-image-koch-" + depth, "kochImage" + depth))) ++
      List(AnswerTableInteraction(ElementId("monks-k1"), key("kochSegmentsCaption"),
        List.tabulate(4)(row => key("kochSegmentsRow" + row)), List(key("kochSegmentsColumn0"), key("kochSegmentsColumn1")),
        List(List("1", "270"), List("4", "90"), List("16", "30"), List("64", "10"))
          .map(_.map(cell => EditableTableCell(expected = Some(AcceptedAnswer.spellings(cell))))),
        Some(key("kochSegmentsRowHeader")))))

  /** The snowflake of three Koch curves to draw with an own recursive `koch`; `closing` follows it in its container. */
  def kochSnowflake(closing: WorkbookElement*): ExerciseContainer =
    ExerciseContainer(ElementId("koch-snowflake"), key("kochSnowflakeTitle"), snowflakeExercise ++ closing)

  private lazy val snowflakeExercise: List[WorkbookElement] = List(
    text("monks-k4-instructions", "kochSnowflakeTask"),
    ProgrammingExercise.recreateTurtleShape(ElementId("monks-k4"), ProgrammingStateTextBased.single(Java, KochStartCode.trim, Set.empty),
      // Turning right keeps the peaks, which point to the left of each side, on the outside.
      ShapeTarget.Drawing(TurtleGraphic(List.fill(3)(kochCommands(270, 2) ++ List(TurtleCommand.Right(120.0))).flatten)),
      comparison = ShapeComparison(LineMatching.Covered()), editorConfig = CreateMonksWorkbook.EditorConfig,
      graders = ProgrammingGraders(snowflakeTests), instructionText = Some(key("kochSnowflakeTask"))))

  /** Koch curve from the current position along the current heading; ends at its end point with the same heading. */
  private[content] def kochCommands(length: Double, depth: Int): List[TurtleCommand[Double]] =
    if depth <= 0 then List(TurtleCommand.Forward(length))
    else {
      val part = kochCommands(length / 3, depth - 1)
      part ++ List(TurtleCommand.Left(60.0)) ++ part ++ List(TurtleCommand.Right(120.0)) ++ part ++ List(TurtleCommand.Left(60.0)) ++ part
    }

  /** Starting code of the snowflake; its names follow the German task text. */
  private[content] val KochStartCode: String =
    """public class Zeichnung {
      |    static void koch(double laenge, int tiefe) {
      |        Turtle.forward(laenge);
      |    }
      |
      |    public static void main(String[] args) {
      |        koch(270.0, 3);
      |    }
      |}
      |""".stripMargin

  private def snowflakeTests: List[ProgrammingTestGrader] = {
    import ProgrammingUnitTestGrader.DrawingTest
    def call(length: Double, depth: Int) = ProgramEntry.call("koch", ProgramValue.Number(length), ProgramValue.Integer(depth))

    // A shape test of one curve: what koch(length, depth) draws against the curve.
    def curveShape(id: String, length: Double, depth: Int, description: Option[String] = None,
        importance: GradingImportance = REQUIRED_TEST): RecreateShapeGrader =
      RecreateShapeGrader(ShapeTarget.Drawing(TurtleGraphic(kochCommands(length, depth))), importance, s"monks-k4-$id",
        ShapeComparison(LineMatching.Covered()), call(length, depth), description.map(key))

    // A call test of the recursion: koch(length, depth) calls koch 1 + 4 + … + 4^depth times, each a third as long
    // and one level less deep than the call it is in, down to depth 0. `length` divides by 3 exactly that far.
    def curveCalls(id: String, length: Int, depth: Int, description: Option[String] = None,
        importance: GradingImportance = REQUIRED_TEST): ProgrammingUnitTestGrader =
      ProgrammingUnitTestGrader.calls(s"monks-k4-$id", call(length, depth), "koch", (0 to depth).map(level => 1 << (2 * level)).sum,
        (0 to depth).map(level => Seq(length / math.pow(3, level), (depth - level).toDouble)), importance, description.map(key))

    List(
      curveShape("base", 90, 0, Some("kochBaseCheck")),
      curveShape("curve", 135, 1, Some("kochCurveCheck")),
      ProgrammingUnitTestGrader("monks-k4-startup", """assert run_program()["status"] == 'Completed'""",
        publicDescription = Some(key("kochStartupCheck")), sharedProgram = true,
        drawingTest = Some(DrawingTest.DrawnBy("koch"))),
      curveCalls("recursion", 135, 3, Some("kochRecursionCheck")),
      curveShape("transfer", 137.5, 4, importance = HIDDEN_TEST),
      curveCalls("transfer-calls", 162, 4, importance = HIDDEN_TEST))
  }
}
