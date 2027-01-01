package it.evadid.workbook.content.test

import it.evadid.workbook.abstractions.WorkbookContentLabel
import it.evadid.workbook.elements.display.LabeledWorkbookElement
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.elements.structure.{ExerciseContainer, LevelConfig, LevelVariants, WorkbookLevel}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.elements.{ContentView, DrawingSource, ProgramSource}

import it.evadid.workbook.interactions.programming.{ExercisePreviews, MaxCommandUsage, ProgrammingEditorConfig, ProgrammingExercise, ProgrammingExerciseStage, ProgrammingGraders}
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.vm.code.defining.BeReference
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel}

import it.evadid.core.datastructures.language.LanguageConfig
import it.evadid.workbook.elements.display.{ContentDisplay, WorkbookSubmissionElement}

import it.evadid.core.datastructures.language.AppLanguage.{English, EvaLanguage, German, Java, JavaScript, Python, SnapLanguage}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget
import it.evadid.core.datastructures.geometry.{Line, Point}
import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageText}
import it.evadid.workbook.session.user.User
import it.evadid.workbook.content.{SharedHeadings, WorkbookFactory}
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
import it.evadid.workbook.interactions.network.{Activation, NetworkAnswer, NetworkDataset, NetworkTrainerMode, NetworkTrainingInteraction, NeuralNetwork}
import it.evadid.workbook.interactions.evacuation.{
  EvacuationConstructFloorInteraction, EvacuationExperiment, EvacuationFlowInteraction,
  EvacuationSimulationInteraction
}

case class CreateTestWorkbook() extends WorkbookFactory {
  private val key = LanguageMapContentId.inGroup("testWorkbook")

  override def createWorkbook: Workbook = {
    workbook(key("WorkbookTitle"),
      List(section1, section2, section3, section4, section5, section6, section7, section8, section9, section10, section11, section12, section13),
      User.AndreGreubel
    )
  }

  override val languages: LanguageConfig = LanguageConfig(List(German, English),
    availableProgrammingLanguages = Seq(SnapLanguage, Python, Java, JavaScript))

  override val levels: LevelConfig = LevelConfig(Seq(WorkbookLevel.Entry, WorkbookLevel.Advanced), Some(WorkbookLevel.Entry))

  override def preloadsTurtle: Boolean = true

  /** The network trainer with a goal, 70 % of the greyscale test images: weights set by hand without training, then all
    * modes.
    */
  lazy val section13: WorkbookSection = WorkbookSection.titled(ElementId("network-training"), key("networkSection"), List(
    ExerciseContainer(ElementId("network-weights-box"), key("networkWeightsTitle"), List(
      ContentDisplay.text(ElementId("network-weights-instructions"), key("networkWeightsTask")),
      NetworkTrainingInteraction(ElementId("network-weights-demo"), NetworkDataset.Grayscale2x2,
        initial = Some(NetworkAnswer(NeuralNetwork.withoutWeights(Seq(4, 3), Activation.Tanh), 0)), minimumPercent = Some(70),
        modes = Seq(NetworkTrainerMode.Weights, NetworkTrainerMode.Test))
    )),
    ExerciseContainer(ElementId("network-training-box"), key("networkExerciseTitle"), List(
      ContentDisplay.text(ElementId("network-training-instructions"), key("networkTask")),
      NetworkTrainingInteraction(ElementId("network-training-demo"), NetworkDataset.Grayscale2x2, minimumPercent = Some(70))
    ))
  ))

  /** A task offered per level: one text answer at entry level, two at advanced level. */
  lazy val section12: WorkbookSection = {

    WorkbookSection.titled(ElementId("level-demo"), key("levelSection"), List(
      LevelVariants(ElementId("level-task"), List(
        LevelVariants.Variant(WorkbookLevel.Entry, ExerciseContainer(ElementId("level-entry"), key("levelEntry"), List(TextInteraction(ElementId("level-entry-text"))))),
        LevelVariants.Variant(WorkbookLevel.Advanced, ExerciseContainer(ElementId("level-advanced"), key("levelAdvanced"),
          List(TextInteraction(ElementId("level-advanced-text")), TextInteraction(ElementId("level-advanced-reason")))))))))
  }

  /** An exercise selection: draw at least two of six shapes, then an optional deepening with three more. */
  lazy val section11: WorkbookSection = {

    def turns(corners: Int, step: Int) = TurtleGraphic(Seq.fill(corners)(Seq(TurtleCommand.Forward(60.0), TurtleCommand.Left(360.0 * step / corners))).flatten)

    def shape(id: String, name: String, graphic: TurtleGraphic) = ExerciseSelection.Choice(MessageText.Entry(key(name)),
      ProgrammingExercise.recreateTurtleShape(ElementId(id), ProgrammingStateSnapStructured.mini.toBeExpression, ShapeTarget.Drawing(graphic),
        editorConfig = ProgrammingEditorConfig.beginnerTurtle.copy(allowedLanguages = List(SnapLanguage, Python, Java, EvaLanguage))))

    WorkbookSection.titled(ElementId("selection-demo"), key("selectionSection"), List(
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

    def polygon(corners: Int) = TurtleGraphic(Seq.fill(corners)(Seq(TurtleCommand.Forward(60.0), TurtleCommand.Left(360.0 / corners))).flatten)

    val squareProgram = ProgrammingState.fromRaw("for _ in range(4):\n    forward(60)\n    left(90)\n", Python, Set(KnownDependencies.turtle))
    WorkbookSection.titled(ElementId("sorting-content-demo"), key("sortingContentSection"), List(
      ExerciseContainer(ElementId("sorting-content-example-box"), SharedHeadings.example, List(
        ContentDisplay(ElementId("sorting-content-example"), WorkbookContent.DerivedContent(WorkbookContent(key("sortingExampleDrawing")), ContentView.Drawing(DrawingSource.Fixed(polygon(6))))))),
      ExerciseContainer(ElementId("derived-comparison-example-box"), key("derivedComparisonTitle"), List(
        ContentDisplay(ElementId("derived-comparison-example"), WorkbookContent.DerivedContent(WorkbookContent(key("derivedComparison")),
          ContentView.Comparison(ProgramSource.AnswerOf(ElementId("turtle-recreate-1")), DrawingSource.TargetOf(ElementId("turtle-recreate-1"), "turtle-recreate-1-grader")))))),
      ExerciseContainer(ElementId("sorting-content-box"), key("sortingTitle"), List(
        AssignmentInteraction.sortingImmediateFeedback(ElementId("sorting-content"), Seq(WorkbookContent(key("sortingFieldSquare")), WorkbookContent(key("sortingFieldTriangle"))), Seq(
          (WorkbookContent.DerivedContent(WorkbookContent(key("sortingItemProgram")), ContentView.Program(ProgramSource.Fixed(squareProgram))), 0, key("sortingWrongSquare")),
          (WorkbookContent.DerivedContent(WorkbookContent(key("sortingItemDrawingA")), ContentView.Drawing(DrawingSource.Fixed(polygon(3)))), 1, key("sortingWrongTriangle")),
          (WorkbookContent(key("sortingItemText")), 1, key("sortingWrongTriangle")),
          (WorkbookContent.DerivedContent(WorkbookContent(key("sortingItemDrawingB")), ContentView.Drawing(DrawingSource.Fixed(polygon(4)))), 0, key("sortingWrongSquare"))))))))
  }

  /** Language-map code in the selected programming language. */
  lazy val section9: WorkbookSection = WorkbookSection.titled(ElementId("code-display-demo"), key("codeDisplaySection"), List(
    ExerciseContainer(ElementId("caesar-box"), key("caesarTitle"), List(
      ContentDisplay(ElementId("caesar-intro"), WorkbookContent(key("caesarIntro"))),
      ContentDisplay(ElementId("caesar-code"), WorkbookContent(key("caesarCipher")))))))

  lazy val section7: WorkbookSection = {

    val instr = key("sec7ex1Instr")
    val solut = key("sec7ex1Solution")
    val scaff = key("sec7ex1scaff1instr")
    val grade = key("sec7ex1grade1Instr")

    val scaffData = ContentForLlmInteraction(
      scaff, Map(
        key("sec7ex1scaff1stud1") -> key("sec7ex1scaff1resp1")
      ))
    val gradeData1 = ContentForLlmInteraction(
      grade, Map(
        key("sec7ex1grade1stud1") -> key("sec7ex1grade1resp1"),
        key("sec7ex1grade1stud2") -> key("sec7ex1grade1resp2")
      )
    )

    WorkbookSection.titled(ElementId("text-feedback-demo"), key("sec7"), List(
      ExerciseContainer(ElementId("text-feedback-demo-box"), key("sec7cont1"), List(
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

    val javaSquareInstructions = key("javaSquareInstructions")

    val cont1 = ExerciseContainer(ElementId("turtle-recreate-tasks"), key("Sec1Cont1"), List(
      // 1
      ContentDisplay(ElementId("instr-test-01"),
        WorkbookContent(key("sec1Instr1"))),
      ProgrammingExercise.recreateTurtleShape(ElementId("turtle-recreate-1"), ProgrammingStateSnapStructured.mini.toBeExpression, ShapeTarget.Drawing(exp1), editorConfig = ProgrammingEditorConfig.beginnerTurtle.copy(allowedLanguages = List(SnapLanguage, Python, Java, EvaLanguage), maxCommandUsage = MaxCommandUsage(occurrencesInCode = Map(BeReference.turtle("forward") -> 5)))),
      // 2
      ContentDisplay(ElementId("instr-test-02"),
        WorkbookContent(key("sec1Instr2"))),
      ProgrammingExercise.recreateTurtleShape(ElementId("Turtle-Recreate-2"), ProgrammingStateSnapStructured.mini.toBeExpression, ShapeTarget.Drawing(exp2), editorConfig = ProgrammingEditorConfig.beginnerTurtle.copy(allowedLanguages = List(SnapLanguage, Python, Java, EvaLanguage), maxCommandUsage = MaxCommandUsage(occurrencesInCode = Map(BeReference.turtle("forward") -> 2))))
    ))
    val cont2 = ExerciseContainer(ElementId("free-and-java-programs"), key("Sec1Cont1"), List(
      // 3
      ContentDisplay(ElementId("instr-test-03"),
        WorkbookContent(key("sec1Instr3"))),
      ProgrammingExercise.free(ElementId("prog-1"), editorConfig = ProgrammingEditorConfig.beginnerTurtle),

      // 4
      ContentDisplay(ElementId("instr-test-04"),
        WorkbookContent(key("sec1Instr4"))),

      ContentDisplay(ElementId("java-square-pilot-instructions"), WorkbookContent(javaSquareInstructions)),
      ProgrammingExercise.java(ElementId("java-square-pilot"), initProgram = ProgrammingState.fromRaw(startingProgramJava, Java), graders = ProgrammingGraders(Seq.empty, Some(javaSquareInstructions)))
    ))

    // Comprehension: the statement drawing the highlighted line (the roof's left side) is clicked in the program.
    // The staged exercise stands between the containers: browser tests open the first and the last editor of this section.
    WorkbookSection.titled(ElementId("sec1Id"), key("Sec1"), Seq[WorkbookElement](cont1) ++ stagedLimits :+ cont2)

  }

  /** One Java program written in two stages (docs/architecture/programming-exercise-stages.md), each a task of its own: first `minimum`
    * and `maximum`, then, after a text leading over, `clamp`, which builds on them; the second stage checks the first
    * one's tests too.
    */
  private lazy val stagedLimits: Seq[WorkbookElement] = {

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
    val console = Seq(ExercisePreviews.console)
    val limits = ProgrammingExercise(ElementId("limits"), ProgrammingState.fromRaw(startingProgram, Java), ProgrammingEditorConfig.java,
      ProgrammingGraders(firstTests ++ clampTests), previews = ExercisePreviews.Listed(console, console))
    Seq(
      ExerciseContainer(ElementId("limits-minimum-maximum-box"), key("limitsTitle1"), List(
        ContentDisplay(ElementId("limits-task-1"), WorkbookContent(key("limitsTask1"))),
        ProgrammingExerciseStage(ElementId("limits-minimum-maximum"), limits, key("limitsTask1"), firstTests.map(_.testId)))),
      ExerciseContainer(ElementId("limits-clamp-box"), key("limitsTitle2"), List(
        ContentDisplay(ElementId("limits-between"), WorkbookContent(key("limitsBetween"))),
        ContentDisplay(ElementId("limits-task-2"), WorkbookContent(key("limitsTask2"))),
        ProgrammingExerciseStage(ElementId("limits-clamp"), limits, key("limitsTask2"), (firstTests ++ clampTests).map(_.testId)))))
  }

  lazy val section2: WorkbookSection = {
    WorkbookSection.titled(ElementId("sec2Id"),
      key("sec2"),
      List(
        ExerciseContainer(ElementId("labelled-instructions"), key("sec2cont1"),
          List(
            LabeledWorkbookElement.text(ElementId("labelled-goal"), key("sec2cont1goalTitle"), key("sec2cont1goalText"), GoalLabel),
            LabeledWorkbookElement.text(ElementId("labelled-task"), key("sec2cont1instTitle"), key("sec2cont1instText"), TaskLabel),
            LabeledWorkbookElement.text(ElementId("labelled-hint"), key("sec2cont1hintTitle"), key("sec2cont1hintText"), HintLabel)
          )
        )
      )
    )
  }

  lazy val section3: WorkbookSection = WorkbookSection.titled(ElementId("qr-summary"), InteractionEditorLabel.QrEditor("Title"), List(
    ExerciseContainer(ElementId("qr-summary-box"), InteractionEditorLabel.QrEditor("Title"), List(
      LabeledWorkbookElement.text(ElementId("qr-summary-task"), InteractionEditorLabel.QrEditor("Title"), key("qrTask"), TaskLabel),
      CreateQrCodeInteraction(ElementId("qr-summary-create"), QrCodeRequirements(minBytes = 32))
    ))
  ))

  lazy val section4: WorkbookSection = WorkbookSection.titled(ElementId("mail-simulator"), InteractionEditorLabel.MailEditor("Title"), List(
    ExerciseContainer(ElementId("grandpa-inbox"), WorkbookContentLabel.DigitalWorkbooks("phishingMailboxExerciseTitle"), List(
      ContentDisplay.text(ElementId("grandpa-inbox-instructions"), WorkbookContentLabel.DigitalWorkbooks("phishingMailboxInstructions")),
      ContentDisplay.text(ElementId("grandpa-inbox-practice"), WorkbookContentLabel.DigitalWorkbooks("phishingMailboxPracticeInstructions")),
      PhishingMailboxData.mailbox(ElementId("mail-simulator-demo"), allowCompose = true)
    ))
  ))

  lazy val section6: WorkbookSection = WorkbookSection.titled(ElementId("sql-editor-demo"), key("sqlTitle"), List(
    ExerciseContainer(ElementId("school-database"), key("sqlExerciseTitle"), List(
      ContentDisplay.text(ElementId("school-database-instructions"), key("sqlInstructions")),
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
  private val submissionTitle = LanguageMapContentId.inGroup("login")("submissionTitle")

  lazy val section8: WorkbookSection = WorkbookSection.titled(ElementId("submission-demo"), submissionTitle, List(
    ExerciseContainer(ElementId("submission-demo-box"), submissionTitle, List(
      WorkbookSubmissionElement(ElementId("submission-demo-form"))
    ))
  ))

  override def workbookId: WorkbookId = WorkbookId("workbookTest")

  lazy val section5: WorkbookSection = WorkbookSection.titled(ElementId("evacuation-construction"), WorkbookContentLabel.DigitalWorkbooks("evacuationTitle"), List(
    ExerciseContainer(ElementId("evacuation-construction-box"), WorkbookContentLabel.DigitalWorkbooks("evacuationTitle"), List(
      ContentDisplay.text(ElementId("evacuation-construct-floor-instructions"), WorkbookContentLabel.DigitalWorkbooks("evacuationExampleTask")),
      EvacuationConstructFloorInteraction(ElementId("evacuation-construct-floor")),
      ContentDisplay.text(ElementId("evacuation-simulation-instructions"), WorkbookContentLabel.DigitalWorkbooks("evacuationExperimentTask")),
      EvacuationSimulationInteraction(ElementId("evacuation-simulation"), EvacuationExperiment(CreateEvacuationWorkbook.corridor)),
      ContentDisplay.text(ElementId("evacuation-flow-instructions"), WorkbookContentLabel.DigitalWorkbooks("evacuationFlowTask")),
      EvacuationFlowInteraction(ElementId("evacuation-flow"))
    ))
  ))

}
