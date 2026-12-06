package it.evadid.homepage.workbook.content.test

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.user.User
import it.evadid.homepage.control.model.*
import it.evadid.homepage.workbook.content.WorkbookFactory
import it.evadid.homepage.workbook.content.wip.EmbroideryPreviewTargets
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.interactions.gpt.GptInteractionElement
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingExercise
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{RecreateTurtleDidacticConfig, TurtleDrawingPolicy, TurtleGraphic, TurtleRecreateShapeInteraction, TurtleStitchExploreProjectElement}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.interactions.programming.state.snap.ProgrammingEditorPalette
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}

/** Separate digital edition: preserves the original workbook and its saved responses. */
case class CreateEmbroideryPreviewWorkbook(override val fullInfo: FullInfo) extends WorkbookFactory {

  override val languages: LanguageConfig = LanguageConfig(List(German, English))

  override val workbookId: String = "EmbroideryPreviewWorkbook"

  override lazy val createWorkbook: Workbook = {
    workbook(
      "embroideryPreviewWorkbook/workbookTitle",
      List(
        introSection,
        firstSection,
        secondSection,
        thirdSection,
        fourthSection,
        fifthSection,
        sixthSection,
        finalSection
      ),
      User.AndreGreubel
    )
  }

  private def createExploreExerciseDownloadInteraction(filename: String): WorkbookElement = {
    val fileRelToResources = "workbookresources/embroidery/existingProjects/" + filename + ".xml"
    TurtleStitchExploreProjectElement(nextId("exploreProject"), fileRelToResources)
  }

  private def recreate(id: String, target: TurtleGraphic,
                       initialCode: String = ""): TurtleRecreateShapeInteraction =
    TurtleRecreateShapeInteraction(id, ProgrammingState.fromRaw(initialCode, Python), target,
      TurtleDrawingPolicy.Strokes,
      Some(RecreateTurtleDidacticConfig.defaultForPalette(ProgrammingEditorPalette.Embroidery)))

  private def createRecreateShapeInteraction(shape: String): WorkbookElement =
    recreate(nextId("embroidery-preview-" + shape), EmbroideryPreviewTargets.shape(shape))

  private lazy val firstSection: WorkbookSection = {

    val textInputGpt1 = createTextInput()

    section(
      "Section1",
      "embroideryPreviewWorkbook/sec1Title",
      List(
        container("embroideryPreviewWorkbook/sec1Ex1Title", List(
          contentDisplay("embroideryPreviewWorkbook/sec1Ex1Instr1"),
          createExploreExerciseDownloadInteraction("simple_forward"),
          contentDisplay("embroideryPreviewWorkbook/sec1Ex1Instr2"),
          textInputGpt1,
          GptInteractionElement("preview-gpt-ex1instr2", textInputGpt1, LanguageMapContentId("embroideryPreviewWorkbook/sec1Ex1Instr1"), List(LanguageMapContentId("embroideryPreviewWorkbook/sec1Ex1Instr1Scaffolding")), List()),
          contentDisplay("embroideryPreviewWorkbook/sec1Ex1Instr3"),
          checklist("embroideryPreviewWorkbook/confirmTaskDone"),
          contentDisplay("embroideryPreviewWorkbook/sec1Ex1Instr4"),
          createTextInput(),
          contentDisplay("embroideryPreviewWorkbook/sec1Ex1Instr5"),
          createTextInput(),
        )),
        container("embroideryPreviewWorkbook/sec1Ex2Title", List(
          contentDisplay("embroideryPreviewWorkbook/sec1Ex2Instr1"),
          createExploreExerciseDownloadInteraction("reset_forward"),
          contentDisplay("embroideryPreviewWorkbook/sec1Ex2Instr2"),
          createTextInput(),
          contentDisplay("embroideryPreviewWorkbook/sec1Ex2Instr3"),
          createTextInput(),
          contentDisplay("embroideryPreviewWorkbook/sec1Ex2Instr4"),
          createTextInput(),
        )),
        container("embroideryPreviewWorkbook/sec1Ex3Title", List(
          contentDisplay("embroideryPreviewWorkbook/sec1Ex3Instr1"),
          createExploreExerciseDownloadInteraction("updown_forward"),
          contentDisplay("embroideryPreviewWorkbook/sec1Ex3Instr2"),
          createTextInput(),
          contentDisplay("embroideryPreviewWorkbook/sec1Ex3Instr3"),
          createTextInput()
        )),
      )
    )
  }

  private lazy val secondSection: WorkbookSection = {

    val gptText1 = createTextInput("preview-gpt-ex-1")

    section(
      "Section2",
      "embroideryPreviewWorkbook/sec2Title",
      List(
        container("embroideryPreviewWorkbook/sec2Ex1Title", List(
          contentDisplay("embroideryPreviewWorkbook/recreateShapeTask"),
          createRecreateShapeInteraction("square"),

          contentDisplay("embroideryPreviewWorkbook/sec2Ex1Instr0"),
          gptText1,
          GptInteractionElement("preview-gpt-s2i1", gptText1, LanguageMapContentId("embroideryPreviewWorkbook/sec2Ex1Instr0"), List(LanguageMapContentId("embroideryPreviewWorkbook/sec2Ex1Instr0Scaffolding")), List()),

          contentDisplay("embroideryPreviewWorkbook/analyzeProgramTask"),
          createExploreExerciseDownloadInteraction("simple_repeat"),

          contentDisplay("embroideryPreviewWorkbook/sec2Ex1Instr1"),
          createTextInput(),
          contentDisplay("embroideryPreviewWorkbook/sec2Ex1Instr2"),
          createTextInput(),
          contentDisplay("embroideryPreviewWorkbook/sec2Ex1Instr3"),
          createTextInput(),
          contentDisplay("embroideryPreviewWorkbook/sec2Ex1Instr4"),
          createTextInput(),
        )),
        container("embroideryPreviewWorkbook/sec2Ex2Title", List(
          contentDisplay("embroideryPreviewWorkbook/analyzeProgramTask"),
          createExploreExerciseDownloadInteraction("complex_repeat"),

          contentDisplay("embroideryPreviewWorkbook/sec2Ex2Instr1"),
          createTextInput(),
          contentDisplay("embroideryPreviewWorkbook/sec2Ex2Instr2"),
          createTextInput(),
          contentDisplay("embroideryPreviewWorkbook/sec2Ex2Instr3"),
          createTextInput(),
          contentDisplay("embroideryPreviewWorkbook/sec2Ex2Instr4"),
          createTextInput(),
        )),
        container("embroideryPreviewWorkbook/sec2Ex3Title", List(
          contentDisplay("embroideryPreviewWorkbook/recreateShapeTask"),
          createRecreateShapeInteraction("two_squares"),
          contentDisplay("embroideryPreviewWorkbook/recreateShapeTask"),
          createRecreateShapeInteraction("four_squares"),
          contentDisplay("embroideryPreviewWorkbook/recreateShapeTask"),
          createRecreateShapeInteraction("five_triangles"),
          contentDisplay("embroideryPreviewWorkbook/recreateShapeTask"),
          createRecreateShapeInteraction("pinwheel"),
        )),
        container("embroideryPreviewWorkbook/sec2Ex4Title", List(
          contentDisplay("embroideryPreviewWorkbook/sec2Ex4Instr1"),
          contentDisplay("embroideryPreviewWorkbook/recreateShapeTask"),
          createRecreateShapeInteraction("squarewheel"),
          contentDisplay("embroideryPreviewWorkbook/recreateShapeTask"),
          createRecreateShapeInteraction("blocky_eight"),
          contentDisplay("embroideryPreviewWorkbook/recreateShapeTask"),
          createRecreateShapeInteraction("repeat_large"),
        )),
      )
    )
  }

  private lazy val thirdSection: WorkbookSection = section(
    "Section3",
    "embroideryPreviewWorkbook/sec3Title",
    List(
      container("embroideryPreviewWorkbook/sec3Ex1Title", List(
        contentDisplay("embroideryPreviewWorkbook/sec3Ex1Instr1"),
        checklist("embroideryPreviewWorkbook/confirmTaskDone"),

        contentDisplay("embroideryPreviewWorkbook/sec3Ex1Instr2"),
        imageResources(LanguageMapContentId("embroideryPreviewWorkbook/fileBlockSquare")),
        checklist("embroideryPreviewWorkbook/confirmTaskDone"),

        contentDisplay("embroideryPreviewWorkbook/sec3Ex1Instr3"),
        imageResources(LanguageMapContentId("embroideryPreviewWorkbook/fileBlockUseSquare")),
        checklist("embroideryPreviewWorkbook/confirmTaskDone"),

        contentDisplay("embroideryPreviewWorkbook/sec3Ex1Instr4"),
        createTextInput(),
      )),
      container("embroideryPreviewWorkbook/sec3Ex2Title", List(

        contentDisplay("embroideryPreviewWorkbook/recreateShapeWithBlocksTask"),
        createRecreateShapeInteraction("five_triangles"),
        contentDisplay("embroideryPreviewWorkbook/recreateShapeWithBlocksTask"),
        createRecreateShapeInteraction("repeat_large"),
        contentDisplay("embroideryPreviewWorkbook/sec3Ex2Instr1"),
        createTextInput()
      )),
      container("embroideryPreviewWorkbook/sec3Ex3Title", List(

        contentDisplay("embroideryPreviewWorkbook/sec3Ex3Instr1"),
        imageResources(LanguageMapContentId("embroideryPreviewWorkbook/fileParameterCreate")),

        contentDisplay("embroideryPreviewWorkbook/sec3Ex3Instr2"),
        imageResources(LanguageMapContentId("embroideryPreviewWorkbook/fileParameterName")),

        contentDisplay("embroideryPreviewWorkbook/sec3Ex3Instr3"),
        createTextInput(),

        contentDisplay("embroideryPreviewWorkbook/recreateShapeWithBlocksTask"),
        createRecreateShapeInteraction("houses_larger"),
      ))
    ))

  private lazy val fourthSection: WorkbookSection =
    section(
      "Section4",
      "embroideryPreviewWorkbook/sec4Title",
      List(
        container("embroideryPreviewWorkbook/sec4Ex1Title", List(

          contentDisplay("embroideryPreviewWorkbook/sec4Ex1Instr1"),

          contentDisplay("embroideryPreviewWorkbook/analyzeProgramTask"),
          createExploreExerciseDownloadInteraction("parameter_error"),

          contentDisplay("embroideryPreviewWorkbook/sec4Ex1Instr2"),
          createTextInput(),

          contentDisplay("embroideryPreviewWorkbook/sec4Ex1Instr3"),
          createTextInput(),

          contentDisplay("embroideryPreviewWorkbook/sec4Ex1Instr4"),
          checklist("embroideryPreviewWorkbook/confirmTaskDone"),

          contentDisplay("embroideryPreviewWorkbook/sec4Ex1Instr5"),
          createTextInput(),

          contentDisplay("embroideryPreviewWorkbook/sec4Ex1Instr6"),
          createTextInput(),
        )),
        container("embroideryPreviewWorkbook/sec4Ex2Title", List(

          contentDisplay("embroideryPreviewWorkbook/recreateShapeWithCountingTask"),
          createRecreateShapeInteraction("houses_larger"),

          contentDisplay("embroideryPreviewWorkbook/recreateShapeWithCountingTask"),
          createRecreateShapeInteraction("circles_larger"),
        ))
      )
    )

  private lazy val introSection: WorkbookSection =
    section(
      "SectionIntro",
      "embroideryPreviewWorkbook/sec0Title",
      List(
        container("embroideryPreviewWorkbook/sec0Ex1Title", List(
          contentDisplay("embroideryPreviewWorkbook/sec0Ex1Instr1"),
          contentDisplay("embroideryPreviewWorkbook/sec0Ex1Instr2"),
          contentDisplay("embroideryPreviewWorkbook/sec0Ex1Instr3"),
        ))
      ))

  private def prompt(name: String): WorkbookElement = contentDisplay("embroideryPreviewWorkbook/" + name)
  private def answer(id: String): WorkbookElement = createTextInput("embroidery-preview-" + id)

  private lazy val fifthSection: WorkbookSection = section("Section5", "embroideryPreviewWorkbook/sec5Title", List(
    container("embroideryPreviewWorkbook/sec5Ex1Title", List(prompt("sec5ModuloIntro")) ++
      (1 to 7).toList.map(i => numberInput("embroideryPreviewWorkbook/sec5Modulo" + i,
        it.evadid.workbook.interactions.basic.LabeledNumberInteraction.NumberType.IntegerLike,
        defaultValue = "", elementId = "embroidery-preview-modulo-" + i))),
    container("embroideryPreviewWorkbook/sec5Ex2Title", List(
      prompt("sec5Predict"), answer("condition-prediction"),
      prompt("sec5Example"), recreate("embroidery-preview-condition-example", EmbroideryPreviewTargets.alternatingShapes,
        EmbroideryPreviewTargets.conditionExample),
      prompt("sec5Explain"), answer("condition-explanation"))),
    container("embroideryPreviewWorkbook/sec5NestedTitle", List(
      prompt("sec5NestedPredict"), answer("nested-condition-prediction"),
      prompt("sec5NestedRun"), recreate("embroidery-preview-nested-condition", EmbroideryPreviewTargets.nestedShapes,
        EmbroideryPreviewTargets.nestedExample),
      prompt("sec5NestedExplain"), answer("nested-condition-explanation"))),
    container("embroideryPreviewWorkbook/sec5Ex3Title", List(
      prompt("sec5Alternate"), recreate("embroidery-preview-alternate", EmbroideryPreviewTargets.housePattern(2)),
      prompt("sec5EveryFourth"), recreate("embroidery-preview-every-fourth", EmbroideryPreviewTargets.housePattern(4)),
      prompt("sec5Reflect"), answer("condition-reflection")))
  ))

  private lazy val sixthSection: WorkbookSection = section("Section6", "embroideryPreviewWorkbook/sec6Title", List(
    container("embroideryPreviewWorkbook/sec6Ex1Title", List(
      prompt("sec6Introduction"), prompt("sec6Run"),
      recreate("embroidery-preview-koch-example", EmbroideryPreviewTargets.koch(0, 50), EmbroideryPreviewTargets.kochExample),
      prompt("sec6Predict"), answer("koch-prediction"))),
    container("embroideryPreviewWorkbook/sec6Ex2Title", List(prompt("sec6Levels")) ++ (0 to 3).toList.flatMap { depth =>
      List(prompt("kochLevel" + depth), recreate("embroidery-preview-koch-growing-" + depth,
        EmbroideryPreviewTargets.koch(depth, 50 * math.pow(3, depth))))
    }),
    container("embroideryPreviewWorkbook/sec6Ex3Title", List(prompt("sec6Length")) ++ (1 to 3).toList.flatMap { depth =>
      List(prompt("kochLevel" + depth), recreate("embroidery-preview-koch-fixed-" + depth, EmbroideryPreviewTargets.koch(depth, 270)))
    } ++ List(prompt("sec6LengthExplain"), answer("koch-length-explanation"))),
    container("embroideryPreviewWorkbook/sec6Ex4Title", List(prompt("sec6Snowflake")) ++ (0 to 3).toList.flatMap { depth =>
      List(prompt("kochLevel" + depth), recreate("embroidery-preview-snowflake-" + depth, EmbroideryPreviewTargets.snowflake(depth)))
    }),
    container("embroideryPreviewWorkbook/sec6Ex5Title", List(
      prompt("sec6Branches"), recreate("embroidery-preview-branches", EmbroideryPreviewTargets.branches),
      prompt("sec6Termination"), answer("recursion-termination")))
  ))

  private lazy val finalSection: WorkbookSection =
    section(
      "Section7",
      "embroideryPreviewWorkbook/sec7Title",
      List(
        container("embroideryPreviewWorkbook/sec7Ex1Title",
          List(
            contentDisplay("embroideryPreviewWorkbook/sec7Ex1Instr1"),
            contentDisplay("embroideryPreviewWorkbook/sec7Ex1Instr2"),
            contentDisplay("embroideryPreviewWorkbook/sec7Ex1Instr3"),
            contentDisplay("embroideryPreviewWorkbook/sec7Ex1Instr4"),
            ProgrammingExercise("embroidery-preview-masterpiece", editorPalette = ProgrammingEditorPalette.Embroidery),
            prompt("sec7DesignReflection"), answer("masterpiece-reflection"),
            checklist("embroideryPreviewWorkbook/sec7Ready", "embroidery-preview-ready-to-stitch"),
          ))
      ))

}
