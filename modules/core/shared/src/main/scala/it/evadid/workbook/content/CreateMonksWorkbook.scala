package it.evadid.workbook.content

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.interactions.programming.{ProgrammingEditorConfig, ProgrammingExercise, ProgrammingGraders, ProgrammingTestGrader}

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.core.datastructures.language.{AppLanguage, LanguageMapContentId}
import it.evadid.workbook.session.user.User
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.workbook.abstractions.{ElementId, WorkbookDisplayElement, WorkbookElement}
import it.evadid.workbook.abstractions.grading.{AcceptedAnswer, GradingImportance}
import it.evadid.workbook.abstractions.grading.GradingImportance.{HIDDEN_TEST, REQUIRED_TEST}
import it.evadid.vm.execution.{ProgramEntry, ProgramValue}
import it.evadid.workbook.elements.display.{ContentDisplay, WorkbookSubmissionElement}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.assignment.AssignmentInteraction
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{LineMatching, RecreateShapeGrader, ShapeComparison, ShapeTarget}
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import it.evadid.workbook.interactions.slideshow.*
import it.evadid.workbook.interactions.table.{AnswerTableInteraction, EditableTableCell}
import it.evadid.workbook.elements.structure.{ExerciseGroup, Workbook}
import it.evadid.workbook.review.ReviewScheme
import it.evadid.workbook.elements.structure.ExerciseContainer
import it.evadid.workbook.elements.structure.WorkbookSection
import it.evadid.workbook.interactions.basic.LabeledCheckboxInteraction

/** Recursion workbook "Die Mönche von Mons Komputarius".
  *
  * Sections: overview, 1 (the monks' story), 2 (the tower story), 3 (editor and recursive drawing),
  * 4 (Koch curve and snowflake) and the submission with the optional survey. Each container groups the
  * questions of one exercise; its title key names it in the language maps.
  *
  * The programming tasks open the Eva editor with Java starting code; their targets are recorded from the
  * sample solutions in [[CreateMonksWorkbook.editorTarget]]. The lead text before an editor is also its
  * instruction inside the editor (see [[editorTask]]). Element IDs are stable per task (`monks-a2`,
  * `monks-e5`, ...) and independent of the displayed text.
  *
  * Assignment tasks use [[AssignmentInteraction.matching]] (connection lines), the survey [[AssignmentInteraction.likert]].
  * The language maps list their keys in order of first use (checked by `MonksWorkbookSpec`).
  */
case class CreateMonksWorkbook() extends WorkbookFactory {

  import CreateMonksWorkbook.*

  override val workbookId: WorkbookId = WorkbookId("MonksWorkbook")

  override def reviewScheme: Option[ReviewScheme] = Some(MonksReviewScheme.scheme)

  override def preloadsTurtle: Boolean = true

  override val languages: LanguageConfig = LanguageConfig(List(AppLanguage.German, AppLanguage.English), Some(AppLanguage.German),
    CreateMonksWorkbook.EditorLanguages, Some(AppLanguage.Java))

  private val key = LanguageMapContentId.inGroup("monksWorkbook")

  /** The descriptive stem of each task's language-map keys (`<stem>Question`, `<stem>Option0`, …); the task ID
    * itself stays the element ID, which identifies saved answers. */
  private val labelStem: Map[String, String] = Map("a1" -> "cardStoryOrder", "a3" -> "finalCardOrder",
    "a4" -> "cardRecursionRoles", "a2" -> "cardMonkCounts", "an" -> "cardTableAnalogy", "a8b" -> "cardMaxActiveCalls",
    "a8c" -> "cardManyCards", "a7" -> "headMonkKnowledge", "a6" -> "heldCardStatements", "c0" -> "towerStory",
    "c1" -> "towerRecursionRoles", "c2" -> "towerTally", "c2b" -> "towerCallCount", "towerCode" -> "towerJavaProgram",
    "strichliste" -> "tallyStatements", "k1" -> "kochSegments")

  private def stem(id: String): String = labelStem.getOrElse(id, throw IllegalArgumentException(s"No label stem for task $id"))


  private def panel(scene: Scene): WorkbookDisplayElement =
    ExerciseGroup(ElementId("monks-panel-" + scene.id),
      text("monks-image-" + scene.id, scene.imageKey) :: (scene.notice.toList ++ scene.lines).map(line => text(s"monks-panel-${scene.id}-$line", line)))

  /** Explanation of the Koch curve of the given depth, followed by its static picture, which carries its caption. */
  private def kochFigure(depth: Int): List[WorkbookElement] =
    List(text(s"koch-$depth-explanation", "kochExplain" + depth), text("monks-image-koch-" + depth, "kochImage" + depth))

  // ---- task builders: the task `id` is the element ID; its label stem determines the language-map keys

  private def text(id: String, name: String): ContentDisplay = ContentDisplay.text(ElementId(id), key(name))

  private def prompt(id: String): WorkbookElement = text(s"monks-$id-prompt", stem(id) + "Prompt")

  /** Options are `<stem>Option0..n-1` unless explicit option keys are given. */
  private def choice(id: String, expected: List[Int], optionCount: Int, multiple: Boolean = false,
      optionKeys: Option[List[String]] = None): WorkbookContentChoiceInteraction =
    WorkbookContentChoiceInteraction.of(ElementId("monks-" + id), key(stem(id) + "Question"),
      optionKeys.getOrElse(List.tabulate(optionCount)(i => s"${stem(id)}Option$i")).map(key), multiple, Some(expected))

  /** Matching task with connection lines: the statements `<stem>Row<i>` on the left, the categories `recursionRole<C>` on
    * the right; `answers` name the correct category for each statement. Categories may be used several times or
    * not at all, so unused categories act as distractors.
    */
  private def matching(id: String, categories: List[String], answers: List[String]): AssignmentInteraction = {
    require(answers.forall(categories.contains), s"Unknown category in $id")
    AssignmentInteraction.matching(ElementId(s"monks-$id-match"), None, answers.indices.map(i => WorkbookContent(key(s"${stem(id)}Row$i"))).toList,
      categories.map(c => WorkbookContent(key("recursionRole" + c.capitalize))), Some(answers.map(categories.indexOf)))
  }

  /** Free-input table. A cell lists accepted spellings separated by `|`; `columns` and `rowHeader` are full
    * language-map keys. */
  private def table(id: String, columns: List[String], answers: List[List[String]], rowHeader: String): AnswerTableInteraction =
    AnswerTableInteraction(ElementId("monks-" + id), key(stem(id) + "Caption"),
      answers.indices.map(i => key(s"${stem(id)}Row$i")).toList, columns.map(key),
      answers.map(_.map(cell => EditableTableCell(expected = Some(AcceptedAnswer.spellings(cell.split('|').toList*))))), Some(key(rowHeader)))

  /** One question per row, answered in a single column. */
  private def singleColumn(id: String, answers: List[String]): AnswerTableInteraction =
    table(id, List("answerColumn"), answers.map(List(_)), "questionColumn")

  /** `items` are listed in their correct order; the interaction shuffles them. */
  private def reorder(id: String, itemCount: Int): ReorderInteraction =
    ReorderInteraction.texts(ElementId("monks-" + id), List.tabulate(itemCount)(i => key(s"${stem(id)}Item$i")), seed = id.hashCode.toLong)

  /** Editor task: the `lead` text followed by a Java turtle editor whose drawing is compared with the sample
    * solution. The lead is also the instruction in the editor's side panel, so both always show the same task. */
  private def editorTask(id: String, lead: String, tests: List[ProgrammingTestGrader] = Nil,
      comparison: ShapeComparison = ShapeComparison()): List[WorkbookElement] =
    List(text(s"monks-$id-instructions", lead), ProgrammingExercise.recreateTurtleShape(
      ElementId("monks-" + id), ProgrammingStateTextBased.fromRaw(EditorCode(id), Java), ShapeTarget.Drawing(editorTarget(id)),
      comparison = comparison, editorConfig = EditorConfig,
      graders = ProgrammingGraders(tests), instructionText = Some(key(lead))))

  private def snowflakeTests: List[ProgrammingTestGrader] = {
    import ProgrammingUnitTestGrader.DrawingTest
    def call(length: Double, depth: Int) = ProgramEntry.call("koch", ProgramValue.Number(length), ProgramValue.Integer(depth))
    // A shape test of one curve: what koch(length, depth) draws against the curve.
    def curveShape(id: String, length: Double, depth: Int, description: Option[String] = None,
        importance: GradingImportance = REQUIRED_TEST): RecreateShapeGrader =
      RecreateShapeGrader(ShapeTarget.Drawing(TurtleGraphic(Sketch.koch(length, depth))), importance, s"monks-k4-$id",
        ShapeComparison(LineMatching.Covered()), call(length, depth), description.map(key))
    // A call test of the recursion: koch(length, depth) calls koch 1 + 4 + … + 4^depth times, each a third as long
    // and one level less deep than the call it is in, down to depth 0. `length` divides by 3 exactly that far.
    def curveCalls(id: String, length: Int, depth: Int, description: Option[String] = None,
        importance: GradingImportance = REQUIRED_TEST): ProgrammingUnitTestGrader =
      ProgrammingUnitTestGrader.calls(s"monks-k4-$id", call(length, depth), "koch", (0 to depth).map(level => 1 << (2 * level)).sum,
        (0 to depth).map(level => Seq(length / math.pow(3, level), (depth - level).toDouble)), importance, description.map(key))

    List(
      curveShape("base", 90, 0, Some("sec4KochBaseCheck")),
      curveShape("curve", 135, 1, Some("sec4KochCurveCheck")),
      ProgrammingUnitTestGrader("monks-k4-startup", """assert run_program()["status"] == 'Completed'""",
        publicDescription = Some(key("sec4KochStartupCheck")), sharedProgram = true,
        drawingTest = Some(DrawingTest.DrawnBy("koch"))),
      curveCalls("recursion", 135, 3, Some("sec4KochRecursionCheck")),
      curveShape("transfer", 137.5, 4, importance = HIDDEN_TEST),
      curveCalls("transfer-calls", 162, 4, importance = HIDDEN_TEST))
  }

  // Building once makes IDs and state references stable across createWorkbook/createEverything calls.
  override lazy val createWorkbook: Workbook = workbook(key("workbookTitle"),
    List(
      WorkbookSection.titled(ElementId("welcomeTitle"), key("welcomeTitle"), List(
        ExerciseContainer(ElementId("monks-overview"), key("welcomeTitle"), List(text("monks-welcome", "welcomeText"))))),
      WorkbookSection.titled(ElementId("monks-story"), key("sec1Title"), List(
        ExerciseContainer(ElementId("monks-story-theater"), key("cardStoryTitle"), List(
          text("monks-story-intro", "introduction"),
          Slideshow(ElementId("monks-theater"), theaterScenes.map(panel)))),
        ExerciseContainer(ElementId("monks-story-theory"), key("cardStoryTheoryTitle"), List(
          prompt("a1"),
          reorder("a1", 8),
          choice("a3", List(1), 4),
          text("recursion-schema-intro", "recursionSchemaIntro"),
          text("recursion-schema-code", "recursionSchemaCode"),
          text("monks-a4-prompt", "cardRecursionRolesPrompt"),
          // "none" is a distractor: no scene belongs to it.
          matching("a4",
            List("abort", "simplify", "call", "combine", "first", "none"),
            List("simplify", "call", "abort", "combine", "first")))),
        ExerciseContainer(ElementId("recursion-flow"), key("recursionFlowTitle"), List(
          singleColumn("a2", List("3", "5", "5 4 2|5,4,2|5, 4, 2|5 , 4 , 2", "5")),
          text("monks-java-intro", "cardJavaIntro"),
          text("monks-java-code", "cardJavaCode"),
          choice("an", List(1), 4),
          text("call-stack-intro", "callStackIntro"),
          Slideshow(ElementId("monks-callstack"), (1 to CallStackSlides).map(i => text(f"monks-image-callstack-$i%02d", f"callStackImage$i%02d"))),
          singleColumn("a8b", List("6")),
          choice("a8c", List(2), 4))),
        ExerciseContainer(ElementId("monks-recursion-properties"), key("recursionPropertiesTitle"), List(
          choice("a7", List(1, 3, 5), 6, multiple = true),
          choice("a6", List(1, 3, 5), 6, multiple = true),
          text("functional-recursion", "functionalOutro"))))),

      WorkbookSection.titled(ElementId("monks-tower"), key("sec2Title"), List(
        ExerciseContainer(ElementId("monks-tower-story"), key("sec2Title"), List(
          prompt("c0"),
          Slideshow(ElementId("monks-counting-story"), countingScenes.map(panel)))),
        ExerciseContainer(ElementId("monks-tower-theory"), key("towerTheoryTitle"), List(
          prompt("c1"),
          // Rebuilding the tower is not part of the algorithm: the tally marks alone carry the result, so
          // "combine" is the distractor here.
          matching("c1",
            List("abort", "simplify", "call", "combine", "none"),
            List("simplify", "call", "abort", "none")),
          table("c2", List("towerTallyColumn0", "towerTallyColumn1", "towerTallyColumn2"),
            List(List("2", "1", "1"), List("1", "2", "2"), List("0", "3", "3")), "towerTallyRowHeader"),
          singleColumn("c2b", List("4")),
          choice("towerCode", List(0), 3))),
        ExerciseContainer(ElementId("monks-tower-properties"), key("towerPropertiesTitle"), List(
          choice("strichliste", List(1, 2, 3, 5), 8, multiple = true),
          text("monks-tower-outro", "sec2Outro"))))),

      WorkbookSection.titled(ElementId("monks-editor"), key("sec3Title"), List(
        ExerciseContainer(ElementId("eva-editor-intro"), key("sec3Ex1Title"),
          editorTask("e1", "sec3Ex1Instr1") ++ editorTask("e3", "sec3Ex1Instr2")),
        ExerciseContainer(ElementId("programming-recursively"), key("sec3Ex2Title"),
          editorTask("e4", "sec3Ex2Instr1") ++ editorTask("e5", "sec3Ex2Instr2") ++ editorTask("e6b", "sec3Ex2Instr3") ++
            List(text("final-exercise-ready", "sec3Ex2Instr4"))))),

      WorkbookSection.titled(ElementId("monks-koch"), key("sec4Title"), List(
        ExerciseContainer(ElementId("koch-curve"), key("sec4Ex1Title"),
          (0 to 2).toList.flatMap(kochFigure) ++ List(
            table("k1", List("kochSegmentsColumn0", "kochSegmentsColumn1"),
              List(List("1", "270"), List("4", "90"), List("16", "30"), List("64", "10")), "kochSegmentsRowHeader"))),
        ExerciseContainer(ElementId("koch-snowflake"), key("sec4Ex2Title"),
          editorTask("k4", "sec4Ex2Instr1", snowflakeTests, ShapeComparison(LineMatching.Covered())) ++ List(text("monks-farewell", "sec4Ex2Instr2"))))),

      WorkbookSection.titled(ElementId("finishTitle"), key("finishTitle"), List[WorkbookElement](
        ExerciseContainer(ElementId("monks-conclusion"), key("closingTitle"), List(text("monks-closing", "closingText"))),
        // Optional survey. Consent is opt-in: the checkbox starts unchecked.
        ExerciseContainer(ElementId("monks-optional-survey"), key("surveyTitle"), List(
          text("monks-survey-intro", "surveyIntro"),
          LabeledCheckboxInteraction(ElementId("monks-survey-consent"), key("surveyConsent")),
          AssignmentInteraction.likert(ElementId("monks-survey"), None, List.tabulate(11)(i => key(s"surveyItem$i")),
            List.tabulate(5)(i => key(s"surveyScale$i"))),
          // Added while the workbook was live: a separate interaction keeps the saved answers of the survey above.
          AssignmentInteraction.likert(ElementId("monks-survey-flowchart"), None, List(key("surveyFlowchartItem")),
            List.tabulate(5)(i => key(s"surveyScale$i"))),
          text("monks-survey-additional", "surveyAdditional"),
          TextInteraction(ElementId("free-feedback")))),
        ExerciseContainer(ElementId("monks-submit"), key("submitTitle"), List(text("monks-submit-instructions", "submitInstruction"), WorkbookSubmissionElement(ElementId("monks-submission"))))))
    ),
    User.AndreGreubel
  )
}

object CreateMonksWorkbook {
  /** Learners work in Snap!, Python or Java. */
  val EditorLanguages: List[AppLanguage.ProgrammingLanguage] = List(AppLanguage.SnapLanguage, AppLanguage.Python, AppLanguage.Java)

  val EditorConfig: ProgrammingEditorConfig = ProgrammingEditorConfig()
    .copy(allowedLanguages = EditorLanguages)

  /** The call stack slideshow of `sortieren("7294")`: five calls, then five returns (`tools/dev/monks-callstack-figure.py`). */
  private val CallStackSlides = 10

  /** One slide: a key image plus the lines shown below it (dialogue prefixed with the speaker in the text, or a
    * short narration). Several beats of the story are aggregated into one slide so the stories stay short.
    */
  case class Scene(id: String, imageKey: String, lines: List[String], notice: Option[String] = None) {
    require(lines.nonEmpty, "A slide needs at least one line")
  }

  /** Slide `number` of a story: image `<imagePrefix><number>` (two digits) and the lines `<linePrefix><number>Line1..lineCount`,
    * optionally preceded by the notice `<linePrefix><number>Notice`, which is shown above the lines. */
  private def storyScene(idPrefix: String, imagePrefix: String, linePrefix: String)(number: Int, lineCount: Int,
      notice: Boolean = false): Scene =
    Scene(idPrefix + number, f"$imagePrefix$number%02d", List.tabulate(lineCount)(line => s"$linePrefix${number}Line${line + 1}"),
      Option.when(notice)(s"$linePrefix${number}Notice"))

  /** The first two slides of the monks' story carry a notice. */
  val theaterScenes: List[Scene] =
    List(1 -> 3, 2 -> 2, 3 -> 15, 4 -> 8, 5 -> 3, 6 -> 4, 7 -> 3, 8 -> 3, 9 -> 5, 10 -> 2, 11 -> 1, 12 -> 9, 13 -> 1)
      .map((number, lines) => storyScene("comp-scene", "cardStoryImage", "cardStory")(number, lines, notice = number <= 2))

  val countingScenes: List[Scene] =
    List(1 -> 8, 2 -> 3, 3 -> 1, 4 -> 5).map((number, lines) => storyScene("count-scene", "towerStoryImage", "towerStory")(number, lines))

  /** Java starting code of the editor tasks. The recursive drawing tasks from E4 on prefill the building-brick
    * methods `stein`, `hoch`, `runter` and `springe` ([[EditorCode.helpers]]).
    * Identifiers follow the German task texts; the class name is free, `Turtle` is reserved by the runner.
    */
  object EditorCode {
    val helpers: String =
      """    static void stein(double breite) {
        |        Turtle.forward(breite);
        |        Turtle.turnLeft(90);
        |        Turtle.forward(20);
        |        Turtle.turnLeft(90);
        |        Turtle.forward(breite);
        |        Turtle.turnLeft(90);
        |        Turtle.forward(20);
        |        Turtle.turnLeft(90);
        |    }
        |
        |    static void hoch() {
        |        Turtle.penUp();
        |        Turtle.turnLeft(90);
        |        Turtle.forward(20);
        |        Turtle.turnRight(90);
        |        Turtle.penDown();
        |    }
        |
        |    static void runter() {
        |        Turtle.penUp();
        |        Turtle.turnRight(90);
        |        Turtle.forward(20);
        |        Turtle.turnLeft(90);
        |        Turtle.penDown();
        |    }
        |
        |    static void springe(double weite) {
        |        Turtle.penUp();
        |        Turtle.forward(weite);
        |        Turtle.penDown();
        |    }
        |""".stripMargin

    private def program(body: String, withHelpers: Boolean = false): String =
      "public class Zeichnung {\n" + (if withHelpers then helpers + "\n" else "") + body.stripMargin + "}\n"

    private val pyramidMain: String =
      """    public static void main(String[] args) {
        |        zeichnePyramide(4);
        |        springe(100);
        |        zeichnePyramide(3);
        |    }
        |"""

    private val byTask: Map[String, String] = Map(
      "e1" -> program(
        """    public static void main(String[] args) {
          |        Turtle.forward(60);
          |        Turtle.turnLeft(90);
          |        // TODO
          |    }
          |"""),
      "e3" -> program(
        """    static void vieleck(int ecken, double laenge) {
          |        // TODO
          |    }
          |
          |    static void springe(double weite) {
          |        // TODO
          |    }
          |
          |    public static void main(String[] args) {
          |        vieleck(4, 60);
          |        // TODO
          |    }
          |"""),
      "e4" -> program(
        """    static void zeichneTurm(int n) {
          |        // TODO
          |    }
          |
          |    public static void main(String[] args) {
          |        zeichneTurm(5);
          |    }
          |""", withHelpers = true),
      "e5" -> program(
        """    static void zeichnePyramide(int n) {
          |        // TODO
          |    }
          |
          |""" + pyramidMain, withHelpers = true),
      // The faulty program draws stairs, so the pyramid from e5 does not already fix it.
      "e6b" -> program(
        """    static void zeichneTreppe(int n) {
          |        if (n == 0) {
          |            return;
          |        }
          |        stein(n * 20);
          |        hoch();
          |        zeichneTreppe(n - 1);
          |    }
          |
          |    public static void main(String[] args) {
          |        zeichneTreppe(4);
          |        springe(120);
          |        zeichneTreppe(3);
          |    }
          |""", withHelpers = true),
      "k4" -> program(
        """    static void koch(double laenge, int tiefe) {
          |        Turtle.forward(laenge);
          |    }
          |
          |    public static void main(String[] args) {
          |        koch(270, 3);
          |    }
          |"""))

    def apply(id: String): String = byTask.getOrElse(id, throw IllegalArgumentException(s"No starting code for $id"))
  }

  /** Records a sample solution as turtle commands. The helper methods mirror [[EditorCode.helpers]],
    * so the recorded strokes are exactly what the Java runner emits for the same solution.
    */
  private[content] object Sketch {

    import TurtleCommand.*

    def stein(breite: Double): List[TurtleCommand[Double]] =
      List.fill(2)(List(Forward(breite), Left(90.0), Forward(20.0), Left(90.0))).flatten

    def hoch(): List[TurtleCommand[Double]] = List(PenUp, Left(90.0), Forward(20.0), Right(90.0), PenDown)

    def runter(): List[TurtleCommand[Double]] = List(PenUp, Right(90.0), Forward(20.0), Left(90.0), PenDown)

    def springe(weite: Double): List[TurtleCommand[Double]] = List(PenUp, Forward(weite), PenDown)

    def vieleck(ecken: Int, laenge: Double): List[TurtleCommand[Double]] =
      List.fill(ecken)(List(Forward(laenge), Left(360.0 / ecken))).flatten

    def turm(n: Int): List[TurtleCommand[Double]] =
      if n <= 0 then Nil else stein(40) ++ hoch() ++ turm(n - 1)

    def pyramide(n: Int): List[TurtleCommand[Double]] =
      if n <= 0 then Nil
      else stein(n * 20) ++ hoch() ++ springe(10) ++ pyramide(n - 1) ++ springe(-10) ++ runter()

    /** Stairs aligned on the left; the turtle returns to where the call began. */
    def treppe(n: Int): List[TurtleCommand[Double]] =
      if n <= 0 then Nil else stein(n * 20) ++ hoch() ++ treppe(n - 1) ++ runter()

    /** Koch curve from the current position along the current heading; ends at its end point with the same heading. */
    def koch(laenge: Double, tiefe: Int): List[TurtleCommand[Double]] =
      if tiefe <= 0 then List(Forward(laenge))
      else {
        val part = koch(laenge / 3, tiefe - 1)
        part ++ List(Left(60.0)) ++ part ++ List(Right(120.0)) ++ part ++ List(Left(60.0)) ++ part
      }
  }

  /** Target drawing of an editor task, recorded from its sample solution. */
  def editorTarget(id: String): TurtleGraphic = {
    import Sketch.*
    val commands: List[TurtleCommand[Double]] = id match {
      case "e1" => List(TurtleCommand.Forward(60.0), TurtleCommand.Left(90.0), TurtleCommand.Forward(20.0),
        TurtleCommand.Left(90.0), TurtleCommand.Forward(60.0), TurtleCommand.Left(90.0), TurtleCommand.Forward(20.0))
      case "e3" => vieleck(4, 60) ++ springe(100) ++ vieleck(6, 40)
      case "e4" => turm(5)
      case "e5" => pyramide(4) ++ springe(100) ++ pyramide(3)
      case "e6b" => treppe(4) ++ springe(120) ++ treppe(3)
      // Turning right keeps the peaks, which point to the left of each side, on the outside.
      case "k4" => List.fill(3)(koch(270, 2) ++ List(TurtleCommand.Right(120.0))).flatten
      case other => throw IllegalArgumentException(s"No editor target for $other")
    }
    TurtleGraphic(commands)
  }
}
