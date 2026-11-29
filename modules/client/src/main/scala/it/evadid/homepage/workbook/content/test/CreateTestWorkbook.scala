package it.evadid.homepage.workbook.content.test

import it.evadid.workbook.abstractions.InteractionEditorLabel

import it.evadid.core.datastructures.language.LanguageConfig
import it.evadid.workbook.elements.display.ContentDisplay

import it.evadid.core.datastructures.language.AppLanguage.{English, EvaLanguage, German, Java, JavaScript, Python, SnapLanguage}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{MaxCommandUsage, RecreateTurtleDidacticConfig, TurtleDrawingPolicy, TurtleRecreateShapeInteraction}
import it.evadid.vm.conversion.expressionsnap.SnapProjectXml
import it.evadid.core.datastructures.geometry.{Line, Point}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.user.User
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.content.WorkbookFactory
import it.evadid.homepage.workbook.content.wip.PhishingMailboxData
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{GoalLabel, HintLabel, TaskLabel}
import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading
import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading.ContentForLlmInteraction
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{ProgrammingExercise, ProgrammingExerciseFullJava}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGraphic.*
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.workbook.interactions.programming.state.snap.ProgrammingEditorPalette
import it.evadid.workbook.interactions.qr.{CreateQrCodeInteraction, QrCodeRequirements}
import it.evadid.workbook.interactions.sql.{SqlCommandExercise, SqlDatabaseConfig}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}

case class CreateTestWorkbook(fullInfo: FullInfo) extends WorkbookFactory {

  override def createWorkbook: Workbook = {
    workbook(
      "TestWorkbook/WorkbookTitle",
      List(section1, section2, section3, section4, section5, section6, section7, section8, section9),
      User.AndreGreubel
    )
  }

  override val languages: LanguageConfig = LanguageConfig(List(German, English),
    availableProgrammingLanguages = Seq(SnapLanguage, Python, Java, JavaScript))

  /** Language-map code in the selected programming language. */
  lazy val section9: WorkbookSection = section("code-display-demo", "TestWorkbook/codeDisplaySection", List(
    ContentDisplay("caesar-intro", LanguageMapContentId("TestWorkbook/caesarIntro")),
    ContentDisplay("caesar-code", LanguageMapContentId("TestWorkbook/caesarCipher"))))

  lazy val section7: WorkbookSection = {

    val instr = LanguageMapContentId("TestWorkbook/sec7ex1Instr")
    val solut = LanguageMapContentId("TestWorkbook/sec7ex1Solution")
    val scaff = LanguageMapContentId("TestWorkbook/sec7ex1scaff1instr")
    val grade = LanguageMapContentId("TestWorkbook/sec7ex1grade1Instr")

    val scaffData = ContentForLlmInteraction(
      scaff, Map(
        LanguageMapContentId("TestWorkbook/sec7ex1scaff1stud1") -> LanguageMapContentId("TestWorkbook/sec7ex1scaff1resp1")
      ))
    val gradeData1 = ContentForLlmInteraction(
      grade, Map(
        LanguageMapContentId("TestWorkbook/sec7ex1grade1stud1") -> LanguageMapContentId("TestWorkbook/sec7ex1grade1resp1"),
        LanguageMapContentId("TestWorkbook/sec7ex1grade1stud2") -> LanguageMapContentId("TestWorkbook/sec7ex1grade1resp2")
      )
    )

    section("text-feedback-demo", "TestWorkbook/sec7", List(
      container("TestWorkbook/sec7cont1", List(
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

    val javaSquareInstructions = LanguageMapContentId("TestWorkbook/javaSquareInstructions")

    val cont1 = container("TestWorkbook/Sec1Cont1", List(
      // 1
      ContentDisplay("instr-test-01",
        LanguageMapContentId("TestWorkbook/Sec1Instr1")),
      TurtleRecreateShapeInteraction(
        "turtle-recreate-1",
        ProgrammingStateRaw(SnapLanguage, SnapProjectXml.mini).toBeExpression,
        exp1,
        TurtleDrawingPolicy.Strokes,
        Some(RecreateTurtleDidacticConfig(
          List(SnapLanguage, Python, Java, EvaLanguage),
          ProgrammingEditorPalette.BeginnerTurtle,
          MaxCommandUsage(occurrencesInCode = Map("forward" -> 5))
        ))
      ),
      // 2
      ContentDisplay("instr-test-02",
        LanguageMapContentId("TestWorkbook/Sec1Instr2")),
      TurtleRecreateShapeInteraction(
        "Turtle-Recreate-2",
        ProgrammingStateRaw(SnapLanguage, SnapProjectXml.mini).toBeExpression,
        exp2,
        TurtleDrawingPolicy.Strokes,
        Some(RecreateTurtleDidacticConfig(
          List(SnapLanguage, Python, Java, EvaLanguage),
          ProgrammingEditorPalette.BeginnerTurtle,
          MaxCommandUsage(occurrencesInCode = Map("forward" -> 2))
        ))
      )
    ))
    val cont2 = container("TestWorkbook/Sec1Cont1", List(
      // 3
      ContentDisplay("instr-test-03",
        LanguageMapContentId("TestWorkbook/Sec1Instr3")),
      ProgrammingExercise("prog-1", editorPalette = ProgrammingEditorPalette.BeginnerTurtle),

      // 4
      ContentDisplay("instr-test-04",
        LanguageMapContentId("TestWorkbook/Sec1Instr4")),

      ContentDisplay("java-square-pilot-instructions", javaSquareInstructions),
      ProgrammingExerciseFullJava("java-square-pilot", startingProgram =
        startingProgramJava, hintTask = Some(javaSquareInstructions))
    ))

    section("sec1Id", "TestWorkbook/Sec1", Seq[WorkbookElement](
      cont1, cont2
    ))

  }

  lazy val section2: WorkbookSection = {
    section(
      "sec2Id",
      "TestWorkbook/sec2",
      List(
        container(
          "TestWorkbook/sec2cont1",
          List(
            instructionLabeledPair("TestWorkbook/sec2cont1goalTitle", "TestWorkbook/sec2cont1goalText", GoalLabel),
            instructionLabeledPair("TestWorkbook/sec2cont1instTitle", "TestWorkbook/sec2cont1instText", TaskLabel),
            instructionLabeledPair("TestWorkbook/sec2cont1hintTitle", "TestWorkbook/sec2cont1hintText", HintLabel)
          )
        )
      )
    )
  }

  lazy val section3: WorkbookSection = section("qr-summary", InteractionEditorLabel.QrEditor("Title").fullId, List(
    container("interactionEditor/QrEditor-Title", List(
      instructionLabeledPair("interactionEditor/QrEditor-Title", "testworkbook/qrTask", TaskLabel),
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

  lazy val section6: WorkbookSection = section("sql-editor-demo", "TestWorkbook/sqlTitle", List(
    container("TestWorkbook/sqlExerciseTitle", List(
      contentDisplay("TestWorkbook/sqlInstructions"),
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
      it.evadid.workbook.elements.display.WorkbookSubmissionElement("submission-demo-form")
    ))
  ))

  override def workbookId: String = "workbookTest"

  lazy val section5: WorkbookSection = section("evacuation-construction", "digitalWorkbooks/evacuationTitle", List(
    container("digitalWorkbooks/evacuationTitle", List(
      contentDisplay("digitalWorkbooks/evacuationExampleTask"),
      it.evadid.workbook.interactions.evacuation.EvacuationConstructFloorInteraction("evacuation-construct-floor")
    ))
  ))

}
