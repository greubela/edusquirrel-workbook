package it.evadid.workbook.content.test

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.elements.structure.{ExerciseContainer, LevelConfig, LevelVariants, WorkbookLevel}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.elements.{ContentView, DrawingSource, ProgramSource}

import it.evadid.workbook.interactions.programming.{ExercisePreviews, MaxCommandUsage, ProgrammingEditorConfig, ProgrammingExercise, ProgrammingExerciseStage, ProgrammingGraders}
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.vm.code.defining.BeCallableReference
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel}

import it.evadid.core.datastructures.language.LanguageConfig
import it.evadid.workbook.elements.display.{ContentDisplay, WorkbookSubmissionElement}

import it.evadid.core.datastructures.language.AppLanguage.{English, EvaLanguage, German, Java, JavaScript, Python, SnapLanguage}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ShapeTarget, TurtleDrawingPolicy}
import it.evadid.core.datastructures.geometry.{Line, Point}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.content.wip.PhishingMailboxData
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{GoalLabel, HintLabel, TaskLabel}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.basic.TextInteraction.{ContentForLlmInteraction, LlmHelp}

import it.evadid.vm.execution.turtle.TurtleGraphic.*
import it.evadid.vm.state.*
import it.evadid.workbook.interactions.qr.{CreateQrCodeInteraction, QrCodeRequirements}
import it.evadid.workbook.interactions.sql.{SqlCommandExercise, SqlDatabaseConfig}
import it.evadid.workbook.elements.structure.{ExerciseSelection, Workbook, WorkbookSection}
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.workbook.interactions.assignment.AssignmentInteraction
import it.evadid.workbook.content.wip.CreateEvacuationWorkbook
import it.evadid.workbook.interactions.evacuation.{
  EvacuationConstructFloorInteraction, EvacuationExperiment, EvacuationFlowInteraction,
  EvacuationSimulationInteraction
}

case class CreateTestWorkbook() extends WorkbookFactory {

  override def createWorkbook: Workbook = {
    workbook(
      "testWorkbook/WorkbookTitle",
      List(section1, section2, section3, section4, section5, section6, section7, section8, section9, section10, section11, section12),
      User.AndreGreubel
    )
  }

  override val languages: LanguageConfig = LanguageConfig(List(German, English),
    availableProgrammingLanguages = Seq(SnapLanguage, Python, Java, JavaScript))

  override val levels: LevelConfig = LevelConfig(Seq(WorkbookLevel.Entry, WorkbookLevel.Advanced), Some(WorkbookLevel.Entry))

  /** A task offered per level: one text answer at entry level, two at advanced level. */
  lazy val section12: WorkbookSection = {
    def key(name: String) = LanguageMapContentId(s"testWorkbook/$name")

    section(ElementId("level-demo"), "testWorkbook/levelSection", List(
      LevelVariants(ElementId("level-task"), List(
        LevelVariants.Variant(WorkbookLevel.Entry, ExerciseContainer(ElementId("level-entry"), key("levelEntry"), List(TextInteraction(ElementId("level-entry-text"))))),
        LevelVariants.Variant(WorkbookLevel.Advanced, ExerciseContainer(ElementId("level-advanced"), key("levelAdvanced"),
          List(TextInteraction(ElementId("level-advanced-text")), TextInteraction(ElementId("level-advanced-reason")))))))))
  }

  /** An exercise selection: draw at least two of six shapes, then an optional deepening with three more. */
  lazy val section11: WorkbookSection = {
    def key(name: String) = LanguageMapContentId(s"testWorkbook/$name")

    def turns(corners: Int, step: Int) = TurtleGraphic(Seq.fill(corners)(Seq(TurtleCommand.Forward(60.0), TurtleCommand.Left(360.0 * step / corners))).flatten)

    def shape(id: String, name: String, graphic: TurtleGraphic) = ExerciseSelection.Choice(key(name),
      ProgrammingExercise.recreateTurtleShape(ElementId(id), ProgrammingStateSnapStructured.mini.toBeExpression, ShapeTarget.Drawing(graphic),
        editorConfig = ProgrammingEditorConfig.beginnerTurtle.copy(allowedLanguages = List(SnapLanguage, Python, Java, EvaLanguage))))

    section(ElementId("selection-demo"), "testWorkbook/selectionSection", List(
      ExerciseSelection(ElementId("selection-shapes"), key("selectionShapes"), 2, List(
        shape("selection-triangle", "selectionTriangle", turns(3, 1)), shape("selection-square", "selectionSquare", turns(4, 1)),
        shape("selection-pentagon", "selectionPentagon", turns(5, 1)), shape("selection-hexagon", "selectionHexagon", turns(6, 1)),
        shape("selection-star", "selectionStar", turns(5, 2)), shape("selection-heptagram", "selectionHeptagram", turns(7, 3)))),
      ExerciseSelection(ElementId("selection-more"), key("selectionMore"), 0, List(
        shape("selection-octagon", "selectionOctagon", turns(8, 1)), shape("selection-octagram", "selectionOctagram", turns(8, 3)),
        shape("selection-nonagram", "selectionNonagram", turns(9, 4))))))
  }

  /** A drawing shown on its own, the answer of another section's exercise against its target, then a sorting exercise
    * whose items are a program, drawings and text.
    */
  lazy val section10: WorkbookSection = {
    def key(name: String) = LanguageMapContentId(s"testWorkbook/$name")

    def polygon(corners: Int) = TurtleGraphic(Seq.fill(corners)(Seq(TurtleCommand.Forward(60.0), TurtleCommand.Left(360.0 / corners))).flatten)

    val squareProgram = ProgrammingState.fromRaw("for _ in range(4):\n    forward(60)\n    left(90)\n", Python, Set(KnownDependencies.turtle))
    section(ElementId("sorting-content-demo"), "testWorkbook/sortingContentSection", List(
      ContentDisplay(ElementId("sorting-content-example"), WorkbookContent.DerivedContent(WorkbookContent(key("sortingExampleDrawing")), ContentView.Drawing(DrawingSource.Fixed(polygon(6))))),
      ContentDisplay(ElementId("derived-comparison-example"), WorkbookContent.DerivedContent(WorkbookContent(key("derivedComparison")),
        ContentView.Comparison(ProgramSource.AnswerOf(ElementId("turtle-recreate-1")), DrawingSource.TargetOf(ElementId("turtle-recreate-1"), "turtle-recreate-1-grader")))),
      AssignmentInteraction.sortingImmediateFeedback(ElementId("sorting-content"), Seq(WorkbookContent(key("sortingFieldSquare")), WorkbookContent(key("sortingFieldTriangle"))), Seq(
        (WorkbookContent.DerivedContent(WorkbookContent(key("sortingItemProgram")), ContentView.Program(ProgramSource.Fixed(squareProgram))), 0, key("sortingWrongSquare")),
        (WorkbookContent.DerivedContent(WorkbookContent(key("sortingItemDrawingA")), ContentView.Drawing(DrawingSource.Fixed(polygon(3)))), 1, key("sortingWrongTriangle")),
        (WorkbookContent(key("sortingItemText")), 1, key("sortingWrongTriangle")),
        (WorkbookContent.DerivedContent(WorkbookContent(key("sortingItemDrawingB")), ContentView.Drawing(DrawingSource.Fixed(polygon(4)))), 0, key("sortingWrongSquare"))))))
  }

  /** Language-map code in the selected programming language. */
  lazy val section9: WorkbookSection = section(ElementId("code-display-demo"), "testWorkbook/codeDisplaySection", List(
    ContentDisplay(ElementId("caesar-intro"), WorkbookContent(LanguageMapContentId("testWorkbook/caesarIntro"))),
    ContentDisplay(ElementId("caesar-code"), WorkbookContent(LanguageMapContentId("testWorkbook/caesarCipher")))))

  lazy val section7: WorkbookSection = {

    val instr = LanguageMapContentId("testWorkbook/sec7ex1Instr")
    val solut = LanguageMapContentId("testWorkbook/sec7ex1Solution")
    val scaff = LanguageMapContentId("testWorkbook/sec7ex1scaff1instr")
    val grade = LanguageMapContentId("testWorkbook/sec7ex1grade1Instr")

    val scaffData = ContentForLlmInteraction(
      scaff, Map(
        LanguageMapContentId("testWorkbook/sec7ex1scaff1stud1") -> LanguageMapContentId("testWorkbook/sec7ex1scaff1resp1")
      ))
    val gradeData1 = ContentForLlmInteraction(
      grade, Map(
        LanguageMapContentId("testWorkbook/sec7ex1grade1stud1") -> LanguageMapContentId("testWorkbook/sec7ex1grade1resp1"),
        LanguageMapContentId("testWorkbook/sec7ex1grade1stud2") -> LanguageMapContentId("testWorkbook/sec7ex1grade1resp2")
      )
    )

    section(ElementId("text-feedback-demo"), "testWorkbook/sec7", List(
      container(ElementId("text-feedback-demo-box"), "testWorkbook/sec7cont1", List(
        ContentDisplay(ElementId("demo-feedback-1-task"), WorkbookContent(instr)),
        TextInteraction(ElementId("demo-feedback-1"), llm = Some(LlmHelp(instr, Some(solut), Some(scaffData), List(gradeData1)))))
      )))
  }

  val exp1 = TurtleLineBasedProgram(List(
    Line[Double](Point(0, 0), Point(100, 0)),
    Line[Double](Point(100, 0), Point(100, 100)),
    Line[Double](Point(100, 100), Point(200, 100))
  ))
  val exp2 = TurtleLineBasedProgram(List(
    Line[Double](Point(0, 0), Point(100, 0)),
    Line[Double](Point(100, 0), Point(100, 100)),
    Line[Double](Point(100, 100), Point(200, 100)),
    Line[Double](Point(100, 100), Point(100, 200)),
  ))

  lazy val section1: WorkbookSection = {

    val startingProgramJava: String =
      """public class Drawing {
        |  static void square(int side) {
        |
        |  }
        |
        |  public static void main(String[] args) {
        |    square(25);
        |  }
        |}
        |""".stripMargin

    val javaSquareInstructions = LanguageMapContentId("testWorkbook/javaSquareInstructions")

    val cont1 = container(ElementId("turtle-recreate-tasks"), "testWorkbook/Sec1Cont1", List(
      // 1
      ContentDisplay(ElementId("instr-test-01"),
        WorkbookContent(LanguageMapContentId("testWorkbook/sec1Instr1"))),
      ProgrammingExercise.recreateTurtleShape(ElementId("turtle-recreate-1"), ProgrammingStateSnapStructured.mini.toBeExpression, ShapeTarget.Drawing(exp1), comparisonPolicy = TurtleDrawingPolicy.Strokes, editorConfig = ProgrammingEditorConfig.beginnerTurtle.copy(allowedLanguages = List(SnapLanguage, Python, Java, EvaLanguage), maxCommandUsage = MaxCommandUsage(occurrencesInCode = Map(BeCallableReference.turtle("forward") -> 5)))),
      // 2
      ContentDisplay(ElementId("instr-test-02"),
        WorkbookContent(LanguageMapContentId("testWorkbook/sec1Instr2"))),
      ProgrammingExercise.recreateTurtleShape(ElementId("Turtle-Recreate-2"), ProgrammingStateSnapStructured.mini.toBeExpression, ShapeTarget.Drawing(exp2), comparisonPolicy = TurtleDrawingPolicy.Strokes, editorConfig = ProgrammingEditorConfig.beginnerTurtle.copy(allowedLanguages = List(SnapLanguage, Python, Java, EvaLanguage), maxCommandUsage = MaxCommandUsage(occurrencesInCode = Map(BeCallableReference.turtle("forward") -> 2))))
    ))
    val cont2 = container(ElementId("free-and-java-programs"), "testWorkbook/Sec1Cont1", List(
      // 3
      ContentDisplay(ElementId("instr-test-03"),
        WorkbookContent(LanguageMapContentId("testWorkbook/sec1Instr3"))),
      ProgrammingExercise.free(ElementId("prog-1"), editorConfig = ProgrammingEditorConfig.beginnerTurtle),

      // 4
      ContentDisplay(ElementId("instr-test-04"),
        WorkbookContent(LanguageMapContentId("testWorkbook/sec1Instr4"))),

      ContentDisplay(ElementId("java-square-pilot-instructions"), WorkbookContent(javaSquareInstructions)),
      ProgrammingExercise.java(ElementId("java-square-pilot"), initProgram = ProgrammingState.fromRaw(startingProgramJava, Java), graders = ProgrammingGraders(Seq.empty, Some(javaSquareInstructions)))
    ))

    // Comprehension: the statement drawing the highlighted line (the roof's left side) is clicked in the program.
    // The staged exercise stands between the containers: browser tests open the first and the last editor of this section.
    section(ElementId("sec1Id"), "testWorkbook/Sec1", Seq[WorkbookElement](cont1) ++ stagedLimits :+ cont2)

  }

  /** One Java program written in two stages (docs/architecture/programming-exercise-stages.md), each a task of its own: first `minimum`
    * and `maximum`, then, after a text leading over, `clamp`, which builds on them; the second stage checks the first
    * one's tests too.
    */
  private lazy val stagedLimits: Seq[WorkbookElement] = {
    def key(name: String) = LanguageMapContentId(s"testWorkbook/$name")

    def test(id: String, code: String) = ProgrammingUnitTestGrader(s"limits-$id", code, publicDescription = Some(key(s"limitsTest${id.capitalize}")),
      sharedProgram = true)

    val startingProgram =
      """public class Limits {
        |  static int minimum(int a, int b) {
        |    return 0;
        |  }
        |
        |  static int maximum(int a, int b) {
        |    return 0;
        |  }
        |
        |  static int clamp(int value, int low, int high) {
        |    return 0;
        |  }
        |
        |  public static void main(String[] args) {
        |    System.out.println(minimum(3, 8));
        |  }
        |}
        |""".stripMargin

    // A Java answer runs as its shared program: tests call its methods through `run_function` (ProgrammingUnitTestGrader).
    def returns(method: String, cases: (String, Int)*) =
      s"assert [run_function(\"$method\", arguments)[\"value\"] for arguments in [${cases.map(_._1).mkString(", ")}]] == " +
        cases.map(_._2).mkString("[", ", ", "]")

    val firstTests = Seq(test("minimum", returns("minimum", "[3, 8]" -> 3, "[8, 3]" -> 3, "[-2, -5]" -> -5)),
      test("maximum", returns("maximum", "[3, 8]" -> 8, "[8, 3]" -> 8, "[-2, -5]" -> -2)))
    val clampTests = Seq(test("clampInside", returns("clamp", "[5, 0, 10]" -> 5)),
      test("clampOutside", returns("clamp", "[-3, 0, 10]" -> 0, "[15, 0, 10]" -> 10)))
    // The program prints rather than draws: its line and editor show the console.
    val console = Seq(DerivedContent(WorkbookContent(InteractionEditorLabel.ProgramExecution("Console")), ContentView.Console(ProgramSource.OwnAnswer)))
    val limits = ProgrammingExercise(ElementId("limits"), ProgrammingState.fromRaw(startingProgram, Java), ProgrammingEditorConfig.java,
      ProgrammingGraders(firstTests ++ clampTests), previews = ExercisePreviews.Listed(console, console))
    Seq(
      container(ElementId("limits-minimum-maximum-box"), "testWorkbook/limitsTitle1", List(
        ContentDisplay(ElementId("limits-task-1"), WorkbookContent(key("limitsTask1"))),
        ProgrammingExerciseStage(ElementId("limits-minimum-maximum"), limits, key("limitsTask1"), firstTests.map(_.testId)))),
      container(ElementId("limits-clamp-box"), "testWorkbook/limitsTitle2", List(
        ContentDisplay(ElementId("limits-between"), WorkbookContent(key("limitsBetween"))),
        ContentDisplay(ElementId("limits-task-2"), WorkbookContent(key("limitsTask2"))),
        ProgrammingExerciseStage(ElementId("limits-clamp"), limits, key("limitsTask2"), (firstTests ++ clampTests).map(_.testId)))))
  }

  lazy val section2: WorkbookSection = {
    section(
      ElementId("sec2Id"),
      "testWorkbook/sec2",
      List(
        container(
          ElementId("labelled-instructions"), "testWorkbook/sec2cont1",
          List(
            labeledInstruction(ElementId("labelled-goal"), "testWorkbook/sec2cont1goalTitle", "testWorkbook/sec2cont1goalText", GoalLabel),
            labeledInstruction(ElementId("labelled-task"), "testWorkbook/sec2cont1instTitle", "testWorkbook/sec2cont1instText", TaskLabel),
            labeledInstruction(ElementId("labelled-hint"), "testWorkbook/sec2cont1hintTitle", "testWorkbook/sec2cont1hintText", HintLabel)
          )
        )
      )
    )
  }

  lazy val section3: WorkbookSection = section(ElementId("qr-summary"), InteractionEditorLabel.QrEditor("Title").fullId, List(
    container(ElementId("qr-summary-box"), "interactionEditor/QrEditor-Title", List(
      labeledInstruction(ElementId("qr-summary-task"), "interactionEditor/QrEditor-Title", "testWorkbook/qrTask", TaskLabel),
      CreateQrCodeInteraction(ElementId("qr-summary-create"), QrCodeRequirements(minBytes = 32))
    ))
  ))

  lazy val section4: WorkbookSection = section(ElementId("mail-simulator"), InteractionEditorLabel.MailEditor("Title").fullId, List(
    container(ElementId("grandpa-inbox"), "digitalWorkbooks/phishingMailboxExerciseTitle", List(
      contentDisplay(ElementId("grandpa-inbox-instructions"), "digitalWorkbooks/phishingMailboxInstructions"),
      contentDisplay(ElementId("grandpa-inbox-practice"), "digitalWorkbooks/phishingMailboxPracticeInstructions"),
      PhishingMailboxData.mailbox(ElementId("mail-simulator-demo"), allowCompose = true)
    ))
  ))

  lazy val section6: WorkbookSection = section(ElementId("sql-editor-demo"), "testWorkbook/sqlTitle", List(
    container(ElementId("school-database"), "testWorkbook/sqlExerciseTitle", List(
      contentDisplay(ElementId("school-database-instructions"), "testWorkbook/sqlInstructions"),
      SqlCommandExercise(
        elementId = ElementId("sql-students-demo"),
        databaseConfig = SqlDatabaseConfig("school_exercises"),
        initialSql =
          """SELECT students.name, students.grade, teachers.name AS teacher
            |FROM students
            |JOIN teachers ON students.teacher_id = teachers.id
            |WHERE students.grade >= 10
            |ORDER BY students.name;""".stripMargin
      )
    ))
  ))

  /** Hands in this workbook's answers by e-mail without creating an account. */
  lazy val section8: WorkbookSection = section(ElementId("submission-demo"), "login/submissionTitle", List(
    container(ElementId("submission-demo-box"), "login/submissionTitle", List(
      WorkbookSubmissionElement(ElementId("submission-demo-form"))
    ))
  ))

  override def workbookId: WorkbookId = WorkbookId("workbookTest")

  lazy val section5: WorkbookSection = section(ElementId("evacuation-construction"), "digitalWorkbooks/evacuationTitle", List(
    container(ElementId("evacuation-construction-box"), "digitalWorkbooks/evacuationTitle", List(
      contentDisplay(ElementId("evacuation-construct-floor-instructions"), "digitalWorkbooks/evacuationExampleTask"),
      EvacuationConstructFloorInteraction(ElementId("evacuation-construct-floor")),
      contentDisplay(ElementId("evacuation-simulation-instructions"), "digitalWorkbooks/evacuationExperimentTask"),
      EvacuationSimulationInteraction(ElementId("evacuation-simulation"), EvacuationExperiment(CreateEvacuationWorkbook.corridor)),
      contentDisplay(ElementId("evacuation-flow-instructions"), "digitalWorkbooks/evacuationFlowTask"),
      EvacuationFlowInteraction(ElementId("evacuation-flow"))
    ))
  ))

}
