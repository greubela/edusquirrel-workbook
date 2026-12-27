package it.evadid.workbook.content.test

import it.evadid.workbook.interactions.programming.{ProgrammingEditorConfig, ProgrammingExercise}

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.content.{EmbroideryExplorations, WorkbookFactory}
import it.evadid.workbook.content.wip.EmbroideryPreviewTargets
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}

import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ShapeTarget, TurtleDrawingPolicy}
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.interactions.basic.{LabeledNumberInteraction, TextInteraction}
import it.evadid.workbook.interactions.basic.TextInteraction.{ContentForLlmInteraction, LlmHelp}

/** Separate digital edition: preserves the original workbook and its saved responses. */
case class CreateEmbroideryPreviewWorkbook() extends WorkbookFactory {

  // Its exercises are offered in Snap!, Python and Java, chosen in the workbook's navigation.
  override val languages: LanguageConfig = LanguageConfig(List(German, English),
    availableProgrammingLanguages = Seq(SnapLanguage, Python, Java), defaultProgrammingLanguage = Some(SnapLanguage))

  override val workbookId: ElementId = ElementId("EmbroideryPreviewWorkbook")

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
        stitchSection,
        finalSection
      ),
      User.AndreGreubel
    )
  }

  private def createExploreExerciseDownloadInteraction(filename: String): WorkbookElement = {
    val fileRelToResources = "workbookresources/embroidery/existingProjects/" + filename + ".xml"
    ProgrammingExercise.exploreProject(nextId("exploreProject"), fileRelToResources)
  }

  private def recreate(id: ElementId, target: TurtleGraphic,
      initialCode: String = ""): ProgrammingExercise =
    ProgrammingExercise.recreateTurtleShape(id, ProgrammingState.fromRaw(initialCode, Python), ShapeTarget.Drawing(target), comparisonPolicy = TurtleDrawingPolicy.Strokes, editorConfig = ProgrammingEditorConfig.embroidery)

  private def createRecreateShapeInteraction(shape: String): WorkbookElement =
    recreate(nextId("embroidery-preview-" + shape), EmbroideryPreviewTargets.shape(shape))

  private def key(name: String) = LanguageMapContentId("embroideryPreviewWorkbook/" + name)

  /** A change to an explored program: the task, the recreation from `code` to what `changed` draws, and the question
    * `describe` with its answer.
    */
  private def change(id: String, code: String, changed: String, describe: String): List[WorkbookElement] =
    List(contentDisplay("embroideryPreviewWorkbook/changeProgramTask"),
      EmbroideryExplorations.change("embroidery-preview-change-" + id, code, changed, key("changeProgramTask")),
      contentDisplay("embroideryPreviewWorkbook/" + describe), createTextInput())

  private lazy val firstSection: WorkbookSection = {

    // The learner can chat with the LLM about the answer (TextInteraction.llm).
    val textInputGpt1 = TextInteraction(nextId(), llm = Some(LlmHelp(LanguageMapContentId("embroideryPreviewWorkbook/sec1Ex1Instr1"),
      hints = Some(ContentForLlmInteraction(LanguageMapContentId("embroideryPreviewWorkbook/sec1Ex1Instr1Scaffolding"), Map.empty)))))

    section(
      ElementId("Section1"),
      "embroideryPreviewWorkbook/sec1Title",
      List(
        container("embroideryPreviewWorkbook/sec1Ex1Title", List(
          contentDisplay("embroideryPreviewWorkbook/sec1Ex1Instr1"),
          contentDisplay("embroideryPreviewWorkbook/sec1Ex1Instr2"),
          textInputGpt1,
          contentDisplay("embroideryPreviewWorkbook/exploreFindLineTask"),
          EmbroideryExplorations.explore("embroidery-preview-explore-forward", EmbroideryExplorations.forwardOnly, 0),
          contentDisplay("embroideryPreviewWorkbook/sec1Ex1Compare"),
          checklist("embroideryPreviewWorkbook/confirmTaskDone"),
        )),
        container("embroideryPreviewWorkbook/sec1Ex3Title", List(
          contentDisplay("embroideryPreviewWorkbook/exploreFindLineTask"),
          EmbroideryExplorations.explore("embroidery-preview-explore-pen", EmbroideryExplorations.penUpAndDown(), 1),
          contentDisplay("embroideryPreviewWorkbook/sec1Ex3Instr2"),
          createTextInput()
        ) ++ change("goto", EmbroideryExplorations.penUpAndDown(), EmbroideryExplorations.penUpAndDown(0, 50), "sec1Ex3Instr3")),
      )
    )
  }

  private lazy val secondSection: WorkbookSection = {

    val gptText1 = TextInteraction(ElementId("preview-gpt-ex-1"), llm = Some(LlmHelp(LanguageMapContentId("embroideryPreviewWorkbook/sec2Ex1Instr0"),
      hints = Some(ContentForLlmInteraction(LanguageMapContentId("embroideryPreviewWorkbook/sec2Ex1Instr0Scaffolding"), Map.empty)))))

    section(
      ElementId("Section2"),
      "embroideryPreviewWorkbook/sec2Title",
      List(
        container("embroideryPreviewWorkbook/sec2Ex1Title", List(
          contentDisplay("embroideryPreviewWorkbook/recreateShapeTask"),
          createRecreateShapeInteraction("square"),

          contentDisplay("embroideryPreviewWorkbook/sec2Ex1Instr0"),
          gptText1,

          contentDisplay("embroideryPreviewWorkbook/exploreFindLineTask"),
          EmbroideryExplorations.explore("embroidery-preview-explore-repeat", EmbroideryExplorations.repeatedTurn(), 1),

          contentDisplay("embroideryPreviewWorkbook/sec2Ex1Instr1"),
          createTextInput(),
        ) ++ change("repeat-3", EmbroideryExplorations.repeatedTurn(), EmbroideryExplorations.repeatedTurn(3), "sec2Ex1Instr2") ++
          change("repeat-6", EmbroideryExplorations.repeatedTurn(), EmbroideryExplorations.repeatedTurn(6), "sec2Ex1Instr3") ++ List(
          contentDisplay("embroideryPreviewWorkbook/sec2Ex1Instr4"),
          createTextInput(),
        )),
        container("embroideryPreviewWorkbook/sec2Ex2Title", List(
          contentDisplay("embroideryPreviewWorkbook/exploreFindLineTask"),
          EmbroideryExplorations.explore("embroidery-preview-explore-nested", EmbroideryExplorations.shapesInARow(), 5),
          contentDisplay("embroideryPreviewWorkbook/sec2Ex2Instr1"),
        ) ++ change("nested-outer", EmbroideryExplorations.shapesInARow(), EmbroideryExplorations.shapesInARow(squares = 4), "sec2Ex2Instr2") ++
          change("nested-inner", EmbroideryExplorations.shapesInARow(), EmbroideryExplorations.shapesInARow(corners = 3), "sec2Ex2Instr3") ++
          change("nested-six", EmbroideryExplorations.shapesInARow(corners = 6), EmbroideryExplorations.shapesInARow(corners = 6, turn = 60),
            "sec2Ex2Instr4")),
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
    ElementId("Section3"),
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
      ElementId("Section4"),
      "embroideryPreviewWorkbook/sec4Title",
      List(
        container("embroideryPreviewWorkbook/sec4Ex1Title", List(

          contentDisplay("embroideryPreviewWorkbook/sec4Ex1Instr1"),

          contentDisplay("embroideryPreviewWorkbook/exploreFindLineTask"),
          EmbroideryExplorations.explore("embroidery-preview-explore-counting", EmbroideryExplorations.countedSquares(fixed = false), 9),

          contentDisplay("embroideryPreviewWorkbook/sec4Ex1Instr2"),
          createTextInput(),

          contentDisplay("embroideryPreviewWorkbook/sec4Ex1Instr3"),
          createTextInput(),

          contentDisplay("embroideryPreviewWorkbook/sec4Ex1Instr4"),
          EmbroideryExplorations.change("embroidery-preview-change-counting-fix", EmbroideryExplorations.countedSquares(fixed = false),
            EmbroideryExplorations.countedSquares(fixed = true), key("sec4Ex1Instr4")),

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
      ElementId("SectionIntro"),
      "embroideryPreviewWorkbook/sec0Title",
      List(
        container("embroideryPreviewWorkbook/sec0Ex1Title", List(
          contentDisplay("embroideryPreviewWorkbook/sec0Ex1Instr1"),
          contentDisplay("embroideryPreviewWorkbook/sec0Ex1Instr2"),
          contentDisplay("embroideryPreviewWorkbook/sec0Ex1Instr3"),
        ))
      ))

  private def prompt(name: String): WorkbookElement = contentDisplay("embroideryPreviewWorkbook/" + name)

  private def answer(id: String): WorkbookElement = createTextInput(ElementId("embroidery-preview-" + id))

  private lazy val fifthSection: WorkbookSection = section(ElementId("Section5"), "embroideryPreviewWorkbook/sec5Title", List(
    container("embroideryPreviewWorkbook/sec5Ex1Title", List(prompt("sec5ModuloIntro")) ++
      (1 to 7).toList.map(i => numberInput("embroideryPreviewWorkbook/sec5Modulo" + i,
        LabeledNumberInteraction.NumberType.IntegerLike,
        defaultValue = "", elementId = ElementId("embroidery-preview-modulo-" + i)))),
    container("embroideryPreviewWorkbook/sec5Ex2Title", List(
      prompt("sec5Predict"), answer("condition-prediction"),
      prompt("sec5Example"), recreate(ElementId("embroidery-preview-condition-example"), EmbroideryPreviewTargets.alternatingShapes,
        EmbroideryPreviewTargets.conditionExample),
      prompt("sec5Explain"), answer("condition-explanation"))),
    container("embroideryPreviewWorkbook/sec5NestedTitle", List(
      prompt("sec5NestedPredict"), answer("nested-condition-prediction"),
      prompt("sec5NestedRun"), recreate(ElementId("embroidery-preview-nested-condition"), EmbroideryPreviewTargets.nestedShapes,
        EmbroideryPreviewTargets.nestedExample),
      prompt("sec5NestedExplain"), answer("nested-condition-explanation"))),
    container("embroideryPreviewWorkbook/sec5Ex3Title", List(
      prompt("sec5Alternate"), recreate(ElementId("embroidery-preview-alternate"), EmbroideryPreviewTargets.housePattern(2)),
      prompt("sec5EveryFourth"), recreate(ElementId("embroidery-preview-every-fourth"), EmbroideryPreviewTargets.housePattern(4)),
      prompt("sec5Reflect"), answer("condition-reflection")))
  ))

  private lazy val sixthSection: WorkbookSection = section(ElementId("Section6"), "embroideryPreviewWorkbook/sec6Title", List(
    container("embroideryPreviewWorkbook/sec6Ex1Title", List(
      prompt("sec6Introduction"), prompt("sec6Run"),
      recreate(ElementId("embroidery-preview-koch-example"), EmbroideryPreviewTargets.koch(0, 50), EmbroideryPreviewTargets.kochExample),
      prompt("sec6Predict"), answer("koch-prediction"))),
    container("embroideryPreviewWorkbook/sec6Ex2Title", List(prompt("sec6Levels")) ++ (0 to 3).toList.flatMap { depth =>
      List(prompt("kochLevel" + depth), recreate(ElementId("embroidery-preview-koch-growing-" + depth),
        EmbroideryPreviewTargets.koch(depth, 50 * math.pow(3, depth))))
    }),
    container("embroideryPreviewWorkbook/sec6Ex3Title", List(prompt("sec6Length")) ++ (1 to 3).toList.flatMap { depth =>
      List(prompt("kochLevel" + depth), recreate(ElementId("embroidery-preview-koch-fixed-" + depth), EmbroideryPreviewTargets.koch(depth, 270)))
    } ++ List(prompt("sec6LengthExplain"), answer("koch-length-explanation"))),
    container("embroideryPreviewWorkbook/sec6Ex4Title", List(prompt("sec6Snowflake")) ++ (0 to 3).toList.flatMap { depth =>
      List(prompt("kochLevel" + depth), recreate(ElementId("embroidery-preview-snowflake-" + depth), EmbroideryPreviewTargets.snowflake(depth)))
    }),
    container("embroideryPreviewWorkbook/sec6Ex5Title", List(
      prompt("sec6Branches"), recreate(ElementId("embroidery-preview-branches"), EmbroideryPreviewTargets.branches),
      prompt("sec6Termination"), answer("recursion-termination")))
  ))

  /** Stitching needs TurtleStitch: its programs keep their stitch blocks and are downloaded and run there. */
  private lazy val stitchSection: WorkbookSection =
    section(
      ElementId("SectionStitches"),
      "embroideryPreviewWorkbook/stitchSectionTitle",
      List(
        container("embroideryPreviewWorkbook/stitchFirstTitle", List(
          contentDisplay("embroideryPreviewWorkbook/stitchIntro"),
          createExploreExerciseDownloadInteraction("simple_forward"),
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
        container("embroideryPreviewWorkbook/stitchTatamiTitle", List(
          contentDisplay("embroideryPreviewWorkbook/analyzeProgramTask"),
          createExploreExerciseDownloadInteraction("parameter_error"),
          contentDisplay("embroideryPreviewWorkbook/sec4Ex1Instr5"),
          createTextInput(),
        ))
      ))

  private lazy val finalSection: WorkbookSection =
    section(
      ElementId("Section7"),
      "embroideryPreviewWorkbook/sec7Title",
      List(
        container("embroideryPreviewWorkbook/sec7Ex1Title",
          List(
            contentDisplay("embroideryPreviewWorkbook/sec7Ex1Instr1"),
            contentDisplay("embroideryPreviewWorkbook/sec7Ex1Instr2"),
            contentDisplay("embroideryPreviewWorkbook/sec7Ex1Instr3"),
            contentDisplay("embroideryPreviewWorkbook/sec7Ex1Instr4"),
            ProgrammingExercise.free(ElementId("embroidery-preview-masterpiece"), editorConfig = ProgrammingEditorConfig.embroidery),
            prompt("sec7DesignReflection"), answer("masterpiece-reflection"),
            checklist("embroideryPreviewWorkbook/sec7Ready", ElementId("embroidery-preview-ready-to-stitch")),
          ))
      ))

}
