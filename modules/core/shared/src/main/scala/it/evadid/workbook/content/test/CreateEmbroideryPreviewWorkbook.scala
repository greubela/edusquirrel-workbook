package it.evadid.workbook.content.test

import it.evadid.workbook.abstractions.WorkbookId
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

  override val workbookId: WorkbookId = WorkbookId("EmbroideryPreviewWorkbook")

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

  private def createExploreExerciseDownloadInteraction(id: String, filename: String): WorkbookElement = {
    val fileRelToResources = "workbookresources/embroidery/existingProjects/" + filename + ".xml"
    ProgrammingExercise.exploreProject(ElementId(id), fileRelToResources)
  }

  private def recreate(id: ElementId, target: TurtleGraphic,
      initialCode: String = ""): ProgrammingExercise =
    ProgrammingExercise.recreateTurtleShape(id, ProgrammingState.fromRaw(initialCode, Python), ShapeTarget.Drawing(target), comparisonPolicy = TurtleDrawingPolicy.Strokes, editorConfig = ProgrammingEditorConfig.embroidery)

  private def recreateShape(id: String, shape: String): WorkbookElement =
    recreate(ElementId(id), EmbroideryPreviewTargets.shape(shape))

  private def key(name: String) = LanguageMapContentId("embroideryPreviewWorkbook/" + name)

  /** A change to an explored program: the task (`change-<id>-task`), the recreation from `code` to what `changed`
    * draws, and the question `describe` (`change-<id>-question`) with its answer (`text-change-<id>`).
    */
  private def change(id: String, code: String, changed: String, describe: String): List[WorkbookElement] =
    List(prompt(s"change-$id-task", "changeProgramTask"),
      EmbroideryExplorations.change("embroidery-preview-change-" + id, code, changed, key("changeProgramTask")),
      prompt(s"change-$id-question", describe), createTextInput(ElementId(s"text-change-$id")))

  private lazy val firstSection: WorkbookSection = {

    // The learner can chat with the LLM about the answer (TextInteraction.llm).
    val textInputGpt1 = TextInteraction(ElementId("text-guess-figure"), llm = Some(LlmHelp(LanguageMapContentId("embroideryPreviewWorkbook/sec1Ex1Instr1"),
      hints = Some(ContentForLlmInteraction(LanguageMapContentId("embroideryPreviewWorkbook/sec1Ex1Instr1Scaffolding"), Map.empty)))))

    section(
      ElementId("Section1"),
      "embroideryPreviewWorkbook/sec1Title",
      List(
        container(ElementId("guess-figure"), "embroideryPreviewWorkbook/sec1Ex1Title", List(
          prompt("guess-figure-instructions", "sec1Ex1Instr1"),
          prompt("guess-figure-question", "sec1Ex1Instr2"),
          textInputGpt1,
          prompt("explore-forward-instructions", "exploreFindLineTask"),
          EmbroideryExplorations.explore("embroidery-preview-explore-forward", EmbroideryExplorations.forwardOnly, 0),
          prompt("guess-figure-compare", "sec1Ex1Compare"),
          checklist(ElementId("check-guess-figure-compared"), "embroideryPreviewWorkbook/confirmTaskDone"),
        )),
        container(ElementId("pen-up-down"), "embroideryPreviewWorkbook/sec1Ex3Title", List(
          prompt("explore-pen-instructions", "exploreFindLineTask"),
          EmbroideryExplorations.explore("embroidery-preview-explore-pen", EmbroideryExplorations.penUpAndDown(), 1),
          prompt("pen-up-down-question", "sec1Ex3Instr2"),
          createTextInput(ElementId("text-pen-up-down"))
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
        container(ElementId("repeat-code"), "embroideryPreviewWorkbook/sec2Ex1Title", List(
          prompt("recreate-square-instructions", "recreateShapeTask"),
          recreateShape("program-recreate-square", "square"),

          prompt("pentagon-question", "sec2Ex1Instr0"),
          gptText1,

          prompt("explore-repeat-instructions", "exploreFindLineTask"),
          EmbroideryExplorations.explore("embroidery-preview-explore-repeat", EmbroideryExplorations.repeatedTurn(), 1),

          prompt("repeat-shape-question", "sec2Ex1Instr1"),
          createTextInput(ElementId("text-repeat-shape")),
        ) ++ change("repeat-3", EmbroideryExplorations.repeatedTurn(), EmbroideryExplorations.repeatedTurn(3), "sec2Ex1Instr2") ++
          change("repeat-6", EmbroideryExplorations.repeatedTurn(), EmbroideryExplorations.repeatedTurn(6), "sec2Ex1Instr3") ++ List(
          prompt("repeat-block-question", "sec2Ex1Instr4"),
          createTextInput(ElementId("text-repeat-block")),
        )),
        container(ElementId("nested-repeat"), "embroideryPreviewWorkbook/sec2Ex2Title", List(
          prompt("explore-nested-instructions", "exploreFindLineTask"),
          EmbroideryExplorations.explore("embroidery-preview-explore-nested", EmbroideryExplorations.shapesInARow(), 5),
          prompt("nested-repeat-intro", "sec2Ex2Instr1"),
        ) ++ change("nested-outer", EmbroideryExplorations.shapesInARow(), EmbroideryExplorations.shapesInARow(squares = 4), "sec2Ex2Instr2") ++
          change("nested-inner", EmbroideryExplorations.shapesInARow(), EmbroideryExplorations.shapesInARow(corners = 3), "sec2Ex2Instr3") ++
          change("nested-six", EmbroideryExplorations.shapesInARow(corners = 6), EmbroideryExplorations.shapesInARow(corners = 6, turn = 60),
            "sec2Ex2Instr4")),
        container(ElementId("programming-repetitions"), "embroideryPreviewWorkbook/sec2Ex3Title", List(
          prompt("recreate-two-squares-instructions", "recreateShapeTask"),
          recreateShape("program-recreate-two-squares", "two_squares"),
          prompt("recreate-four-squares-instructions", "recreateShapeTask"),
          recreateShape("program-recreate-four-squares", "four_squares"),
          prompt("recreate-five-triangles-instructions", "recreateShapeTask"),
          recreateShape("program-recreate-five-triangles", "five_triangles"),
          prompt("recreate-pinwheel-instructions", "recreateShapeTask"),
          recreateShape("program-recreate-pinwheel", "pinwheel"),
        )),
        container(ElementId("further-repetitions"), "embroideryPreviewWorkbook/sec2Ex4Title", List(
          prompt("further-repetitions-intro", "sec2Ex4Instr1"),
          prompt("recreate-squarewheel-instructions", "recreateShapeTask"),
          recreateShape("program-recreate-squarewheel", "squarewheel"),
          prompt("recreate-blocky-eight-instructions", "recreateShapeTask"),
          recreateShape("program-recreate-blocky-eight", "blocky_eight"),
          prompt("recreate-repeat-large-instructions", "recreateShapeTask"),
          recreateShape("program-recreate-repeat-large", "repeat_large"),
        )),
      )
    )
  }

  private lazy val thirdSection: WorkbookSection = section(
    ElementId("Section3"),
    "embroideryPreviewWorkbook/sec3Title",
    List(
      container(ElementId("own-blocks"), "embroideryPreviewWorkbook/sec3Ex1Title", List(
        prompt("new-block-instructions", "sec3Ex1Instr1"),
        checklist(ElementId("check-new-block-created"), "embroideryPreviewWorkbook/confirmTaskDone"),

        prompt("square-block-instructions", "sec3Ex1Instr2"),
        imageResources(ElementId("square-block-image"), LanguageMapContentId("embroideryPreviewWorkbook/fileBlockSquare")),
        checklist(ElementId("check-square-block-filled"), "embroideryPreviewWorkbook/confirmTaskDone"),

        prompt("square-block-call-instructions", "sec3Ex1Instr3"),
        imageResources(ElementId("square-block-call-image"), LanguageMapContentId("embroideryPreviewWorkbook/fileBlockUseSquare")),
        checklist(ElementId("check-square-block-called"), "embroideryPreviewWorkbook/confirmTaskDone"),

        prompt("own-blocks-notice-question", "sec3Ex1Instr4"),
        createTextInput(ElementId("text-own-blocks-notice")),
      )),
      container(ElementId("use-own-blocks"), "embroideryPreviewWorkbook/sec3Ex2Title", List(

        prompt("recreate-five-triangles-with-blocks-instructions", "recreateShapeWithBlocksTask"),
        recreateShape("program-recreate-five-triangles-with-blocks", "five_triangles"),
        prompt("recreate-repeat-large-with-blocks-instructions", "recreateShapeWithBlocksTask"),
        recreateShape("program-recreate-repeat-large-with-blocks", "repeat_large"),
        prompt("own-blocks-names-question", "sec3Ex2Instr1"),
        createTextInput(ElementId("text-own-blocks-names"))
      )),
      container(ElementId("blocks-with-data"), "embroideryPreviewWorkbook/sec3Ex3Title", List(

        prompt("parameter-create-instructions", "sec3Ex3Instr1"),
        imageResources(ElementId("parameter-create-image"), LanguageMapContentId("embroideryPreviewWorkbook/fileParameterCreate")),

        prompt("parameter-name-instructions", "sec3Ex3Instr2"),
        imageResources(ElementId("parameter-name-image"), LanguageMapContentId("embroideryPreviewWorkbook/fileParameterName")),

        prompt("parameter-name-question", "sec3Ex3Instr3"),
        createTextInput(ElementId("text-parameter-name")),

        prompt("recreate-houses-larger-with-blocks-instructions", "recreateShapeWithBlocksTask"),
        recreateShape("program-recreate-houses-larger-with-blocks", "houses_larger"),
      ))
    ))

  private lazy val fourthSection: WorkbookSection =
    section(
      ElementId("Section4"),
      "embroideryPreviewWorkbook/sec4Title",
      List(
        container(ElementId("analyze-counting-repetitions"), "embroideryPreviewWorkbook/sec4Ex1Title", List(

          prompt("counting-repetitions-intro", "sec4Ex1Instr1"),

          prompt("explore-counting-instructions", "exploreFindLineTask"),
          EmbroideryExplorations.explore("embroidery-preview-explore-counting", EmbroideryExplorations.countedSquares(fixed = false), 9),

          prompt("counting-blocks-question", "sec4Ex1Instr2"),
          createTextInput(ElementId("text-counting-blocks")),

          prompt("counting-error-question", "sec4Ex1Instr3"),
          createTextInput(ElementId("text-counting-error")),

          prompt("counting-fix-instructions", "sec4Ex1Instr4"),
          EmbroideryExplorations.change("embroidery-preview-change-counting-fix", EmbroideryExplorations.countedSquares(fixed = false),
            EmbroideryExplorations.countedSquares(fixed = true), key("sec4Ex1Instr4")),

          prompt("counting-benefit-question", "sec4Ex1Instr6"),
          createTextInput(ElementId("text-counting-benefit")),
        )),
        container(ElementId("use-counting-repetitions"), "embroideryPreviewWorkbook/sec4Ex2Title", List(

          prompt("houses-larger-instructions", "recreateShapeWithCountingTask"),
          recreateShape("program-recreate-houses-larger", "houses_larger"),

          prompt("circles-larger-instructions", "recreateShapeWithCountingTask"),
          recreateShape("program-recreate-circles-larger", "circles_larger"),
        ))
      )
    )

  private lazy val introSection: WorkbookSection =
    section(
      ElementId("SectionIntro"),
      "embroideryPreviewWorkbook/sec0Title",
      List(
        container(ElementId("workshop-aim"), "embroideryPreviewWorkbook/sec0Ex1Title", List(
          prompt("workshop-goal", "sec0Ex1Instr1"),
          prompt("workshop-part-programming", "sec0Ex1Instr2"),
          prompt("workshop-part-embroidery", "sec0Ex1Instr3"),
        ))
      ))

  private def prompt(id: String, name: String): WorkbookElement = contentDisplay(ElementId(id), "embroideryPreviewWorkbook/" + name)

  private def answer(id: String): WorkbookElement = createTextInput(ElementId("embroidery-preview-" + id))

  private lazy val fifthSection: WorkbookSection = section(ElementId("Section5"), "embroideryPreviewWorkbook/sec5Title", List(
    container(ElementId("division-remainder"), "embroideryPreviewWorkbook/sec5Ex1Title", List(prompt("division-remainder-intro", "sec5ModuloIntro")) ++
      (1 to 7).toList.map(i => numberInput(ElementId("embroidery-preview-modulo-" + i), "embroideryPreviewWorkbook/sec5Modulo" + i,
        LabeledNumberInteraction.NumberType.IntegerLike,
        defaultValue = ""))),
    container(ElementId("explore-conditionals"), "embroideryPreviewWorkbook/sec5Ex2Title", List(
      prompt("condition-prediction-question", "sec5Predict"), answer("condition-prediction"),
      prompt("condition-example-instructions", "sec5Example"), recreate(ElementId("embroidery-preview-condition-example"), EmbroideryPreviewTargets.alternatingShapes,
        EmbroideryPreviewTargets.conditionExample),
      prompt("condition-explanation-question", "sec5Explain"), answer("condition-explanation"))),
    container(ElementId("nested-conditionals"), "embroideryPreviewWorkbook/sec5NestedTitle", List(
      prompt("nested-condition-prediction-question", "sec5NestedPredict"), answer("nested-condition-prediction"),
      prompt("nested-condition-instructions", "sec5NestedRun"), recreate(ElementId("embroidery-preview-nested-condition"), EmbroideryPreviewTargets.nestedShapes,
        EmbroideryPreviewTargets.nestedExample),
      prompt("nested-condition-explanation-question", "sec5NestedExplain"), answer("nested-condition-explanation"))),
    container(ElementId("conditions-in-patterns"), "embroideryPreviewWorkbook/sec5Ex3Title", List(
      prompt("alternate-instructions", "sec5Alternate"), recreate(ElementId("embroidery-preview-alternate"), EmbroideryPreviewTargets.housePattern(2)),
      prompt("every-fourth-instructions", "sec5EveryFourth"), recreate(ElementId("embroidery-preview-every-fourth"), EmbroideryPreviewTargets.housePattern(4)),
      prompt("condition-reflection-question", "sec5Reflect"), answer("condition-reflection")))
  ))

  private lazy val sixthSection: WorkbookSection = section(ElementId("Section6"), "embroideryPreviewWorkbook/sec6Title", List(
    container(ElementId("block-calls-itself"), "embroideryPreviewWorkbook/sec6Ex1Title", List(
      prompt("recursion-intro", "sec6Introduction"), prompt("koch-example-instructions", "sec6Run"),
      recreate(ElementId("embroidery-preview-koch-example"), EmbroideryPreviewTargets.koch(0, 50), EmbroideryPreviewTargets.kochExample),
      prompt("koch-prediction-question", "sec6Predict"), answer("koch-prediction"))),
    container(ElementId("koch-growing"), "embroideryPreviewWorkbook/sec6Ex2Title", List(prompt("koch-growing-intro", "sec6Levels")) ++ (0 to 3).toList.flatMap { depth =>
      List(prompt(s"koch-growing-$depth-label", "kochLevel" + depth), recreate(ElementId("embroidery-preview-koch-growing-" + depth),
        EmbroideryPreviewTargets.koch(depth, 50 * math.pow(3, depth))))
    }),
    container(ElementId("koch-fixed"), "embroideryPreviewWorkbook/sec6Ex3Title", List(prompt("koch-fixed-intro", "sec6Length")) ++ (1 to 3).toList.flatMap { depth =>
      List(prompt(s"koch-fixed-$depth-label", "kochLevel" + depth), recreate(ElementId("embroidery-preview-koch-fixed-" + depth), EmbroideryPreviewTargets.koch(depth, 270)))
    } ++ List(prompt("koch-length-explanation-question", "sec6LengthExplain"), answer("koch-length-explanation"))),
    container(ElementId("koch-snowflake"), "embroideryPreviewWorkbook/sec6Ex4Title", List(prompt("koch-snowflake-intro", "sec6Snowflake")) ++ (0 to 3).toList.flatMap { depth =>
      List(prompt(s"koch-snowflake-$depth-label", "kochLevel" + depth), recreate(ElementId("embroidery-preview-snowflake-" + depth), EmbroideryPreviewTargets.snowflake(depth)))
    }),
    container(ElementId("branching-star"), "embroideryPreviewWorkbook/sec6Ex5Title", List(
      prompt("branches-instructions", "sec6Branches"), recreate(ElementId("embroidery-preview-branches"), EmbroideryPreviewTargets.branches),
      prompt("recursion-termination-question", "sec6Termination"), answer("recursion-termination")))
  ))

  /** Stitching needs TurtleStitch: its programs keep their stitch blocks and are downloaded and run there. */
  private lazy val stitchSection: WorkbookSection =
    section(
      ElementId("SectionStitches"),
      "embroideryPreviewWorkbook/stitchSectionTitle",
      List(
        container(ElementId("first-stitch-program"), "embroideryPreviewWorkbook/stitchFirstTitle", List(
          prompt("stitches-intro", "stitchIntro"),
          createExploreExerciseDownloadInteraction("program-explore-simple-forward", "simple_forward"),
          prompt("first-stitch-program-instructions", "sec1Ex1Instr3"),
          checklist(ElementId("check-first-stitch-program-run"), "embroideryPreviewWorkbook/confirmTaskDone"),
          prompt("stitch-count-question", "sec1Ex1Instr4"),
          createTextInput(ElementId("text-stitch-count")),
          prompt("run-again-question", "sec1Ex1Instr5"),
          createTextInput(ElementId("text-run-again")),
        )),
        container(ElementId("second-stitch-program"), "embroideryPreviewWorkbook/sec1Ex2Title", List(
          prompt("second-stitch-program-instructions", "sec1Ex2Instr1"),
          createExploreExerciseDownloadInteraction("program-explore-reset-forward", "reset_forward"),
          prompt("second-program-difference-question", "sec1Ex2Instr2"),
          createTextInput(ElementId("text-second-program-difference")),
          prompt("run-stitch-length-question", "sec1Ex2Instr3"),
          createTextInput(ElementId("text-run-stitch-length")),
          prompt("cross-stitch-question", "sec1Ex2Instr4"),
          createTextInput(ElementId("text-cross-stitch")),
        )),
        container(ElementId("stitches-in-program"), "embroideryPreviewWorkbook/stitchTatamiTitle", List(
          prompt("stitch-program-instructions", "analyzeProgramTask"),
          createExploreExerciseDownloadInteraction("program-explore-stitch-parameters", "parameter_error"),
          prompt("green-part-question", "sec4Ex1Instr5"),
          createTextInput(ElementId("text-green-part")),
        ))
      ))

  private lazy val finalSection: WorkbookSection =
    section(
      ElementId("Section7"),
      "embroideryPreviewWorkbook/sec7Title",
      List(
        container(ElementId("masterpiece"), "embroideryPreviewWorkbook/sec7Ex1Title",
          List(
            prompt("masterpiece-intro", "sec7Ex1Instr1"),
            prompt("masterpiece-requirements-intro", "sec7Ex1Instr2"),
            prompt("masterpiece-requirements", "sec7Ex1Instr3"),
            prompt("masterpiece-saved", "sec7Ex1Instr4"),
            ProgrammingExercise.free(ElementId("embroidery-preview-masterpiece"), editorConfig = ProgrammingEditorConfig.embroidery),
            prompt("masterpiece-reflection-question", "sec7DesignReflection"), answer("masterpiece-reflection"),
            checklist(ElementId("embroidery-preview-ready-to-stitch"), "embroideryPreviewWorkbook/sec7Ready"),
          ))
      ))

}
