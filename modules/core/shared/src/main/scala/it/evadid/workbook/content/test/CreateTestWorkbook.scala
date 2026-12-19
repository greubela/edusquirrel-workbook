package it.evadid.workbook.content.test

import it.evadid.workbook.elements.{ContentView, DrawingSource, ProgramSource}

import it.evadid.workbook.interactions.programming.{MaxCommandUsage, ProgrammingEditorConfig, ProgrammingExercise, ProgrammingGraders}
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.vm.code.defining.BeCallableReference
import it.evadid.workbook.abstractions.InteractionEditorLabel

import it.evadid.core.datastructures.language.LanguageConfig
import it.evadid.workbook.elements.display.{ContentDisplay, WorkbookSubmissionElement}

import it.evadid.core.datastructures.language.AppLanguage.{English, EvaLanguage, German, Java, JavaScript, Python, SnapLanguage}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{TurtleDrawingPolicy}
import it.evadid.core.datastructures.geometry.{Line, Point}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.content.wip.PhishingMailboxData
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{GoalLabel, HintLabel, TaskLabel}
import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading
import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading.ContentForLlmInteraction

import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGraphic.*
import it.evadid.vm.state.*
import it.evadid.workbook.interactions.qr.{CreateQrCodeInteraction, QrCodeRequirements}
import it.evadid.workbook.interactions.sql.{SqlCommandExercise, SqlDatabaseConfig}
import it.evadid.workbook.elements.structure.{ExerciseSelection, Workbook, WorkbookSection}
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGraphic
import it.evadid.workbook.interactions.sorting.sortingExercise.{SortingInteraction, SortingItem}
import it.evadid.workbook.interactions.evacuation.{EvacuationConstructFloorInteraction, EvacuationFlowInteraction}

case class CreateTestWorkbook() extends WorkbookFactory {

  override def createWorkbook: Workbook = {
    workbook(
      "testWorkbook/WorkbookTitle",
      List(section1, section2, section3, section4, section5, section6, section7, section8, section9, section10, section11),
      User.AndreGreubel
    )
  }

  override val languages: LanguageConfig = LanguageConfig(List(German, English),
    availableProgrammingLanguages = Seq(SnapLanguage, Python, Java, JavaScript))

  /** An exercise selection: draw at least two of six shapes, then an optional deepening with three more. */
  lazy val section11: WorkbookSection = {
    def key(name: String) = LanguageMapContentId(s"testWorkbook/$name")

    def turns(corners: Int, step: Int) = TurtleGraphic(Seq.fill(corners)(Seq(TurtleCommand.Forward(60.0), TurtleCommand.Left(360.0 * step / corners))).flatten)

    def shape(id: String, name: String, graphic: TurtleGraphic) = ExerciseSelection.Choice(key(name),
      ProgrammingExercise.recreateTurtleShape(id, ProgrammingStateSnapStructured.mini.toBeExpression, graphic,
        editorConfig = ProgrammingEditorConfig.beginnerTurtle.copy(allowedLanguages = List(SnapLanguage, Python, Java, EvaLanguage))))

    section("selection-demo", "testWorkbook/selectionSection", List(
      ExerciseSelection("selection-shapes", key("selectionShapes"), 2, List(
        shape("selection-triangle", "selectionTriangle", turns(3, 1)), shape("selection-square", "selectionSquare", turns(4, 1)),
        shape("selection-pentagon", "selectionPentagon", turns(5, 1)), shape("selection-hexagon", "selectionHexagon", turns(6, 1)),
        shape("selection-star", "selectionStar", turns(5, 2)), shape("selection-heptagram", "selectionHeptagram", turns(7, 3)))),
      ExerciseSelection("selection-more", key("selectionMore"), 0, List(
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
    section("sorting-content-demo", "testWorkbook/sortingContentSection", List(
      ContentDisplay("sorting-content-example", WorkbookContent.DerivedContent(WorkbookContent(key("sortingExampleDrawing")), ContentView.Drawing(DrawingSource.Fixed(polygon(6))))),
      ContentDisplay("derived-comparison-example", WorkbookContent.DerivedContent(WorkbookContent(key("derivedComparison")),
        ContentView.Comparison(ProgramSource.AnswerOf("turtle-recreate-1"), DrawingSource.TargetOf("turtle-recreate-1")))),
      SortingInteraction("sorting-content", Seq(WorkbookContent(key("sortingFieldSquare")), WorkbookContent(key("sortingFieldTriangle"))), Seq(
        SortingItem(WorkbookContent.DerivedContent(WorkbookContent(key("sortingItemProgram")), ContentView.Program(ProgramSource.Fixed(squareProgram))), 0, key("sortingWrongSquare")),
        SortingItem(WorkbookContent.DerivedContent(WorkbookContent(key("sortingItemDrawingA")), ContentView.Drawing(DrawingSource.Fixed(polygon(3)))), 1, key("sortingWrongTriangle")),
        SortingItem(WorkbookContent(key("sortingItemText")), 1, key("sortingWrongTriangle")),
        SortingItem(WorkbookContent.DerivedContent(WorkbookContent(key("sortingItemDrawingB")), ContentView.Drawing(DrawingSource.Fixed(polygon(4)))), 0, key("sortingWrongSquare"))))))
  }

  /** Language-map code in the selected programming language. */
  lazy val section9: WorkbookSection = section("code-display-demo", "testWorkbook/codeDisplaySection", List(
    ContentDisplay("caesar-intro", WorkbookContent(LanguageMapContentId("testWorkbook/caesarIntro"))),
    ContentDisplay("caesar-code", WorkbookContent(LanguageMapContentId("testWorkbook/caesarCipher")))))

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

    section("text-feedback-demo", "testWorkbook/sec7", List(
      container("testWorkbook/sec7cont1", List(
        TextInputWithScaffoldingAndGrading(
          "demo-feedback-1",
          instr,
          Some(solut),
          Some(scaffData),
          List(gradeData1)
        ))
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

    val cont1 = container("testWorkbook/Sec1Cont1", List(
      // 1
      ContentDisplay("instr-test-01",
        WorkbookContent(LanguageMapContentId("testWorkbook/sec1Instr1"))),
      ProgrammingExercise.recreateTurtleShape("turtle-recreate-1", ProgrammingStateSnapStructured.mini.toBeExpression, exp1, comparisonPolicy = TurtleDrawingPolicy.Strokes, editorConfig = ProgrammingEditorConfig.beginnerTurtle.copy(allowedLanguages = List(SnapLanguage, Python, Java, EvaLanguage), maxCommandUsage = MaxCommandUsage(occurrencesInCode = Map(BeCallableReference.turtle("forward") -> 5)))),
      // 2
      ContentDisplay("instr-test-02",
        WorkbookContent(LanguageMapContentId("testWorkbook/sec1Instr2"))),
      ProgrammingExercise.recreateTurtleShape("Turtle-Recreate-2", ProgrammingStateSnapStructured.mini.toBeExpression, exp2, comparisonPolicy = TurtleDrawingPolicy.Strokes, editorConfig = ProgrammingEditorConfig.beginnerTurtle.copy(allowedLanguages = List(SnapLanguage, Python, Java, EvaLanguage), maxCommandUsage = MaxCommandUsage(occurrencesInCode = Map(BeCallableReference.turtle("forward") -> 2))))
    ))
    val cont2 = container("testWorkbook/Sec1Cont1", List(
      // 3
      ContentDisplay("instr-test-03",
        WorkbookContent(LanguageMapContentId("testWorkbook/sec1Instr3"))),
      ProgrammingExercise.free("prog-1", editorConfig = ProgrammingEditorConfig.beginnerTurtle),

      // 4
      ContentDisplay("instr-test-04",
        WorkbookContent(LanguageMapContentId("testWorkbook/sec1Instr4"))),

      ContentDisplay("java-square-pilot-instructions", WorkbookContent(javaSquareInstructions)),
      ProgrammingExercise.java("java-square-pilot", initProgram = ProgrammingState.fromRaw(startingProgramJava, Java), graders = ProgrammingGraders(Seq.empty, Some(javaSquareInstructions)))
    ))

    // Comprehension: the statement drawing the highlighted line (the roof's left side) is clicked in the program.
    section("sec1Id", "testWorkbook/Sec1", Seq[WorkbookElement](
      cont1, cont2
    ))

  }

  lazy val section2: WorkbookSection = {
    section(
      "sec2Id",
      "testWorkbook/sec2",
      List(
        container(
          "testWorkbook/sec2cont1",
          List(
            labeledInstruction("testWorkbook/sec2cont1goalTitle", "testWorkbook/sec2cont1goalText", GoalLabel),
            labeledInstruction("testWorkbook/sec2cont1instTitle", "testWorkbook/sec2cont1instText", TaskLabel),
            labeledInstruction("testWorkbook/sec2cont1hintTitle", "testWorkbook/sec2cont1hintText", HintLabel)
          )
        )
      )
    )
  }

  lazy val section3: WorkbookSection = section("qr-summary", InteractionEditorLabel.QrEditor("Title").fullId, List(
    container("interactionEditor/QrEditor-Title", List(
      labeledInstruction("interactionEditor/QrEditor-Title", "testWorkbook/qrTask", TaskLabel),
      CreateQrCodeInteraction("qr-summary-create", QrCodeRequirements(minBytes = 32))
    ))
  ))

  lazy val section4: WorkbookSection = section("mail-simulator", InteractionEditorLabel.MailEditor("Title").fullId, List(
    container("digitalWorkbooks/phishingMailboxExerciseTitle", List(
      contentDisplay("digitalWorkbooks/phishingMailboxInstructions"),
      contentDisplay("digitalWorkbooks/phishingMailboxPracticeInstructions"),
      PhishingMailboxData.mailbox("mail-simulator-demo", allowCompose = true)
    ))
  ))

  lazy val section6: WorkbookSection = section("sql-editor-demo", "testWorkbook/sqlTitle", List(
    container("testWorkbook/sqlExerciseTitle", List(
      contentDisplay("testWorkbook/sqlInstructions"),
      SqlCommandExercise(
        elementId = "sql-students-demo",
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
  lazy val section8: WorkbookSection = section("submission-demo", "login/submissionTitle", List(
    container("login/submissionTitle", List(
      WorkbookSubmissionElement("submission-demo-form")
    ))
  ))

  override def workbookId: String = "workbookTest"

  lazy val section5: WorkbookSection = section("evacuation-construction", "digitalWorkbooks/evacuationTitle", List(
    container("digitalWorkbooks/evacuationTitle", List(
      contentDisplay("digitalWorkbooks/evacuationExampleTask"),
      EvacuationConstructFloorInteraction("evacuation-construct-floor"),
      contentDisplay("digitalWorkbooks/evacuationFlowTask"),
      EvacuationFlowInteraction("evacuation-flow")
    ))
  ))

}
