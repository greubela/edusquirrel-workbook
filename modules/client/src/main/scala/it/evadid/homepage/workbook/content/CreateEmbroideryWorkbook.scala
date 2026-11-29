package it.evadid.homepage.workbook.content

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.user.User
import it.evadid.homepage.control.model.*
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.interactions.gpt.GptInteractionElement
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{TurtleStitchExploreProjectElement, TurtleStitchRecreateShapeInteractionLegacy}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}

case class CreateEmbroideryWorkbook(override val fullInfo: FullInfo) extends WorkbookFactory {

  override val languages: LanguageConfig = LanguageConfig(List(German, English, Spanish, French, Ukrainian, Danish, Turkish))

  override val workbookId: String = "EmbroideryWorkbook" // todo: Lang map should automatically prefix this

  override lazy val createWorkbook: Workbook = {
    workbook(
      "EmbroideryWorkbook/workbookTitle",
      List(
        introSection,
        firstSection,
        secondSection,
        thirdSection,
        fourthSection,
        fifthSection,
        //sixthSection,
        finalSection
      ),
      User.AndreGreubel
    )
  }

  private def createExploreExerciseDownloadInteraction(filename: String): WorkbookElement = {
    val fileRelToResources = "workbookresources/embroidery/existingProjects/" + filename + ".xml"
    //TurtleStitchExploreProjectExercise.createElementLine(fullInfo, fileDesc)
    TurtleStitchExploreProjectElement(nextId("exploreProject"), fileRelToResources)
  }

  private def createRecreateShapeUploadInteraction(imageName: String): WorkbookElement = {
    //val fileDesc = fullInfo.contentControl.fileFactory.relativeToResourceFolder("workbookresources/embroidery/desiredShapes/" + imageName + ".png")
    val nameRelToResources = "workbookresources/embroidery/desiredShapes/" + imageName + ".png"
    //val imgElement = HtmlImageElement(fileDesc, fullInfo)
    //TurtleStitchRecreateShapeExercise.createInteractionElement(fullInfo, nextId("recreateShape"), imgElement)
    TurtleStitchRecreateShapeInteractionLegacy(nextId("recreateShape"), nameRelToResources)
  }


  private lazy val firstSection: WorkbookSection = {

    val textInputGpt1 = createTextInput()

    section(
      "Section1",
      "EmbroideryWorkbook/section1Title",
      List(
        container("EmbroideryWorkbook/Ex1Title", List(
          contentDisplay("EmbroideryWorkbook/Ex1Instr1"),
          createExploreExerciseDownloadInteraction("simple_forward"),
          contentDisplay("EmbroideryWorkbook/Ex1Instr2"),
          textInputGpt1,
          GptInteractionElement("gpt-ex1instr2", textInputGpt1, LanguageMapContentId("EmbroideryWorkbook/Ex1Instr1"), List(LanguageMapContentId("EmbroideryWorkbook/Ex1Instr1Scaff")), List()),
          contentDisplay("EmbroideryWorkbook/Ex1Instr3"),
          checklist("EmbroideryWorkbook/ConfirmSteps"),
          contentDisplay("EmbroideryWorkbook/Ex1Instr4"),
          createTextInput(),
          contentDisplay("EmbroideryWorkbook/Ex1Instr5"),
          createTextInput(),
        )),
        container("EmbroideryWorkbook/Ex2Title", List(
          contentDisplay("EmbroideryWorkbook/Ex2Instr1"),
          createExploreExerciseDownloadInteraction("reset_forward"),
          contentDisplay("EmbroideryWorkbook/Ex2Instr2"),
          createTextInput(),
          contentDisplay("EmbroideryWorkbook/Ex2Instr3"),
          createTextInput(),
          contentDisplay("EmbroideryWorkbook/Ex2Instr4"),
          createTextInput(),
        )),
        container("EmbroideryWorkbook/Ex3Title", List(
          contentDisplay("EmbroideryWorkbook/Ex3Instr1"),
          createExploreExerciseDownloadInteraction("updown_forward"),
          contentDisplay("EmbroideryWorkbook/Ex3Instr2"),
          createTextInput(),
          contentDisplay("EmbroideryWorkbook/Ex3Instr3"),
          createTextInput()
        )),
      )
    )
  }


  private lazy val secondSection: WorkbookSection = {

    val gptText1 = createTextInput("gpt-ex-1")

    section(
      "Section2",
      "EmbroideryWorkbook/section2Title",
      List(
        container("EmbroideryWorkbook/S2E1Title", List(
          contentDisplay("EmbroideryWorkbook/RecreateShape"),
          createRecreateShapeUploadInteraction("square"),

          contentDisplay("EmbroideryWorkbook/S2E1I0"),
          gptText1,
          GptInteractionElement("gpt-s2i1", gptText1, LanguageMapContentId("EmbroideryWorkbook/S2E1I0"), List(LanguageMapContentId("EmbroideryWorkbook/S2E1I0Scaff")), List()),

          contentDisplay("EmbroideryWorkbook/AnalyzeProgram"),
          createExploreExerciseDownloadInteraction("simple_repeat"),

          contentDisplay("EmbroideryWorkbook/S2E1I1"),
          createTextInput(),
          contentDisplay("EmbroideryWorkbook/S2E1I2"),
          createTextInput(),
          contentDisplay("EmbroideryWorkbook/S2E1I3"),
          createTextInput(),
          contentDisplay("EmbroideryWorkbook/S2E1I4"),
          createTextInput(),
        )),
        container("EmbroideryWorkbook/S2E2Title", List(
          contentDisplay("EmbroideryWorkbook/AnalyzeProgram"),
          createExploreExerciseDownloadInteraction("complex_repeat"),

          contentDisplay("EmbroideryWorkbook/S2E2I1"),
          createTextInput(),
          contentDisplay("EmbroideryWorkbook/S2E2I2"),
          createTextInput(),
          contentDisplay("EmbroideryWorkbook/S2E2I3"),
          createTextInput(),
          contentDisplay("EmbroideryWorkbook/S2E2I4"),
          createTextInput(),
        )),
        container("EmbroideryWorkbook/S2E3Title", List(
          contentDisplay("EmbroideryWorkbook/RecreateShape"),
          createRecreateShapeUploadInteraction("two_squares"),
          contentDisplay("EmbroideryWorkbook/RecreateShape"),
          createRecreateShapeUploadInteraction("four_squares"),
          contentDisplay("EmbroideryWorkbook/RecreateShape"),
          createRecreateShapeUploadInteraction("five_triangles"),
          contentDisplay("EmbroideryWorkbook/RecreateShape"),
          createRecreateShapeUploadInteraction("pinwheel"),
        )),
        container("EmbroideryWorkbook/S2E4Title", List(
          contentDisplay("EmbroideryWorkbook/S2E4I1"),
          contentDisplay("EmbroideryWorkbook/RecreateShape"),
          createRecreateShapeUploadInteraction("squarewheel"),
          contentDisplay("EmbroideryWorkbook/RecreateShape"),
          createRecreateShapeUploadInteraction("blocky_eight"),
          contentDisplay("EmbroideryWorkbook/RecreateShape"),
          createRecreateShapeUploadInteraction("repeat_large"),
        )),
      )
    )
  }

  private lazy val thirdSection: WorkbookSection = section(
    "Section3",
    "EmbroideryWorkbook/section3Title",
    List(
      container("EmbroideryWorkbook/S3E1Title", List(
        contentDisplay("EmbroideryWorkbook/S3E1I1"),
        checklist("EmbroideryWorkbook/ConfirmSteps"),

        contentDisplay("EmbroideryWorkbook/S3E1I2"),
        imageResources(LanguageMapContentId("EmbroideryWorkbook/fileBlockSquare")),
        checklist("EmbroideryWorkbook/ConfirmSteps"),

        contentDisplay("EmbroideryWorkbook/S3E1I3"),
        imageResources(LanguageMapContentId("EmbroideryWorkbook/fileBlockUseSquare")),
        checklist("EmbroideryWorkbook/ConfirmSteps"),

        contentDisplay("EmbroideryWorkbook/S3E1I4"),
        createTextInput(),
      )),
      container("EmbroideryWorkbook/S3E2Title", List(

        contentDisplay("EmbroideryWorkbook/RecreateShapeWithBlocks"),
        createRecreateShapeUploadInteraction("five_triangles"),
        contentDisplay("EmbroideryWorkbook/RecreateShapeWithBlocks"),
        createRecreateShapeUploadInteraction("repeat_large"),
        contentDisplay("EmbroideryWorkbook/S3E2I1"),
        createTextInput()
      )),
      container("EmbroideryWorkbook/S3E3Title", List(

        contentDisplay("EmbroideryWorkbook/S3E3I1"),
        imageResources(LanguageMapContentId("EmbroideryWorkbook/fileParameterCreate")),

        contentDisplay("EmbroideryWorkbook/S3E3I2"),
        imageResources(LanguageMapContentId("EmbroideryWorkbook/fileParameterName")),

        contentDisplay("EmbroideryWorkbook/S3E3I3"),
        createTextInput(),

        contentDisplay("EmbroideryWorkbook/RecreateShapeWithBlocks"),
        createRecreateShapeUploadInteraction("houses_larger"),
      ))
    ))


  private lazy val fourthSection: WorkbookSection =
    section(
      "Section4",
      "EmbroideryWorkbook/section4Title",
      List(
        container("EmbroideryWorkbook/S4E1Title", List(

          contentDisplay("EmbroideryWorkbook/S4E1I1"),

          contentDisplay("EmbroideryWorkbook/AnalyzeProgram"),
          createExploreExerciseDownloadInteraction("parameter_error"),

          contentDisplay("EmbroideryWorkbook/S4E1I2"),
          createTextInput(),

          contentDisplay("EmbroideryWorkbook/S4E1I3"),
          createTextInput(),

          contentDisplay("EmbroideryWorkbook/S4E1I4"),
          checklist("EmbroideryWorkbook/ConfirmSteps"),

          contentDisplay("EmbroideryWorkbook/S4E1I5"),
          createTextInput(),

          contentDisplay("EmbroideryWorkbook/S4E1I6"),
          createTextInput(),
        )),
        container("EmbroideryWorkbook/S4E2Title", List(

          contentDisplay("EmbroideryWorkbook/RecreateShapeWithCounting"),
          createRecreateShapeUploadInteraction("houses_larger"),

          contentDisplay("EmbroideryWorkbook/RecreateShapeWithCounting"),
          createRecreateShapeUploadInteraction("circles_larger"),
        ))
      )
    )


  private lazy val introSection: WorkbookSection =
    section(
      "SectionIntro",
      "EmbroideryWorkbook/section0Title",
      List(
        container("EmbroideryWorkbook/S0E1Title", List(
          contentDisplay("EmbroideryWorkbook/S0E1I1"),
          contentDisplay("EmbroideryWorkbook/S0E1I2"),
          contentDisplay("EmbroideryWorkbook/S0E1I3"),
        ))
      ))

  private lazy val fifthSection: WorkbookSection =
    section(
      "Section5",
      "EmbroideryWorkbook/section5Title",
      List(
        container("EmbroideryWorkbook/S5E1Title", List(
          contentDisplay("EmbroideryWorkbook/S5E1I1"),
          //HtmlButtonElement.withTextLabel(fullInfo, "EmbroideryWorkbook/downloadButton", _ => DownloadHelper.downloadFromUrl("workbook.pdf", URL("https://evadid.it/edusquirrel/resources/workbookpdfs/20250402StickmaschineArbeitsheft.pdf")))
        ))
      ))

  private lazy val sixthSection: WorkbookSection =
    section(
      "Section6",
      "EmbroideryWorkbook/section6Title",
      List(
        container(
          "EmbroideryWorkbook/S6E1Title",
          List(contentDisplay("EmbroideryWorkbook/S6E1I1"),
          ))
      ))


  private lazy val finalSection: WorkbookSection =
    section(
      "Section7",
      "EmbroideryWorkbook/section7Title",
      List(
        container("EmbroideryWorkbook/S7E1Title",
          List(
            contentDisplay("EmbroideryWorkbook/S7E1I1"),
            contentDisplay("EmbroideryWorkbook/S7E1I2"),
            contentDisplay("EmbroideryWorkbook/S7E1I3"),
            contentDisplay("EmbroideryWorkbook/S7E1I4"),
            createRecreateShapeUploadInteraction("empty"),
          ))
      ))


}
