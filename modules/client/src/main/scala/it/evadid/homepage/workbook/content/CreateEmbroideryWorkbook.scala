package it.evadid.homepage.workbook.content

import it.evadid.workbook.interactions.programming.ProgrammingExercise

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.user.User
import it.evadid.homepage.control.model.*
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.interactions.gpt.GptInteractionElement
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{TurtleStitchRecreateShapeInteractionLegacy}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}

case class CreateEmbroideryWorkbook(override val fullInfo: FullInfo) extends WorkbookFactory {

  override val languages: LanguageConfig = LanguageConfig(List(German, English, Spanish, French, Ukrainian, Danish, Turkish))

  override val workbookId: String = "EmbroideryWorkbook" // todo: Lang map should automatically prefix this

  override lazy val createWorkbook: Workbook = {
    workbook(
      "embroideryWorkbook/workbookTitle",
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
    ProgrammingExercise.exploreProject(nextId("exploreProject"), fileRelToResources)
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
      "embroideryWorkbook/sec1Title",
      List(
        container("embroideryWorkbook/sec1Ex1Title", List(
          contentDisplay("embroideryWorkbook/sec1Ex1Instr1"),
          createExploreExerciseDownloadInteraction("simple_forward"),
          contentDisplay("embroideryWorkbook/sec1Ex1Instr2"),
          textInputGpt1,
          GptInteractionElement("gpt-ex1instr2", textInputGpt1, LanguageMapContentId("embroideryWorkbook/sec1Ex1Instr1"), List(LanguageMapContentId("embroideryWorkbook/sec1Ex1Instr1Scaffolding")), List()),
          contentDisplay("embroideryWorkbook/sec1Ex1Instr3"),
          checklist("embroideryWorkbook/confirmTaskDone"),
          contentDisplay("embroideryWorkbook/sec1Ex1Instr4"),
          createTextInput(),
          contentDisplay("embroideryWorkbook/sec1Ex1Instr5"),
          createTextInput(),
        )),
        container("embroideryWorkbook/sec1Ex2Title", List(
          contentDisplay("embroideryWorkbook/sec1Ex2Instr1"),
          createExploreExerciseDownloadInteraction("reset_forward"),
          contentDisplay("embroideryWorkbook/sec1Ex2Instr2"),
          createTextInput(),
          contentDisplay("embroideryWorkbook/sec1Ex2Instr3"),
          createTextInput(),
          contentDisplay("embroideryWorkbook/sec1Ex2Instr4"),
          createTextInput(),
        )),
        container("embroideryWorkbook/sec1Ex3Title", List(
          contentDisplay("embroideryWorkbook/sec1Ex3Instr1"),
          createExploreExerciseDownloadInteraction("updown_forward"),
          contentDisplay("embroideryWorkbook/sec1Ex3Instr2"),
          createTextInput(),
          contentDisplay("embroideryWorkbook/sec1Ex3Instr3"),
          createTextInput()
        )),
      )
    )
  }

  private lazy val secondSection: WorkbookSection = {

    val gptText1 = createTextInput("gpt-ex-1")

    section(
      "Section2",
      "embroideryWorkbook/sec2Title",
      List(
        container("embroideryWorkbook/sec2Ex1Title", List(
          contentDisplay("embroideryWorkbook/recreateShapeTask"),
          createRecreateShapeUploadInteraction("square"),

          contentDisplay("embroideryWorkbook/sec2Ex1Instr0"),
          gptText1,
          GptInteractionElement("gpt-s2i1", gptText1, LanguageMapContentId("embroideryWorkbook/sec2Ex1Instr0"), List(LanguageMapContentId("embroideryWorkbook/sec2Ex1Instr0Scaffolding")), List()),

          contentDisplay("embroideryWorkbook/analyzeProgramTask"),
          createExploreExerciseDownloadInteraction("simple_repeat"),

          contentDisplay("embroideryWorkbook/sec2Ex1Instr1"),
          createTextInput(),
          contentDisplay("embroideryWorkbook/sec2Ex1Instr2"),
          createTextInput(),
          contentDisplay("embroideryWorkbook/sec2Ex1Instr3"),
          createTextInput(),
          contentDisplay("embroideryWorkbook/sec2Ex1Instr4"),
          createTextInput(),
        )),
        container("embroideryWorkbook/sec2Ex2Title", List(
          contentDisplay("embroideryWorkbook/analyzeProgramTask"),
          createExploreExerciseDownloadInteraction("complex_repeat"),

          contentDisplay("embroideryWorkbook/sec2Ex2Instr1"),
          createTextInput(),
          contentDisplay("embroideryWorkbook/sec2Ex2Instr2"),
          createTextInput(),
          contentDisplay("embroideryWorkbook/sec2Ex2Instr3"),
          createTextInput(),
          contentDisplay("embroideryWorkbook/sec2Ex2Instr4"),
          createTextInput(),
        )),
        container("embroideryWorkbook/sec2Ex3Title", List(
          contentDisplay("embroideryWorkbook/recreateShapeTask"),
          createRecreateShapeUploadInteraction("two_squares"),
          contentDisplay("embroideryWorkbook/recreateShapeTask"),
          createRecreateShapeUploadInteraction("four_squares"),
          contentDisplay("embroideryWorkbook/recreateShapeTask"),
          createRecreateShapeUploadInteraction("five_triangles"),
          contentDisplay("embroideryWorkbook/recreateShapeTask"),
          createRecreateShapeUploadInteraction("pinwheel"),
        )),
        container("embroideryWorkbook/sec2Ex4Title", List(
          contentDisplay("embroideryWorkbook/sec2Ex4Instr1"),
          contentDisplay("embroideryWorkbook/recreateShapeTask"),
          createRecreateShapeUploadInteraction("squarewheel"),
          contentDisplay("embroideryWorkbook/recreateShapeTask"),
          createRecreateShapeUploadInteraction("blocky_eight"),
          contentDisplay("embroideryWorkbook/recreateShapeTask"),
          createRecreateShapeUploadInteraction("repeat_large"),
        )),
      )
    )
  }

  private lazy val thirdSection: WorkbookSection = section(
    "Section3",
    "embroideryWorkbook/sec3Title",
    List(
      container("embroideryWorkbook/sec3Ex1Title", List(
        contentDisplay("embroideryWorkbook/sec3Ex1Instr1"),
        checklist("embroideryWorkbook/confirmTaskDone"),

        contentDisplay("embroideryWorkbook/sec3Ex1Instr2"),
        imageResources(LanguageMapContentId("embroideryWorkbook/fileBlockSquare")),
        checklist("embroideryWorkbook/confirmTaskDone"),

        contentDisplay("embroideryWorkbook/sec3Ex1Instr3"),
        imageResources(LanguageMapContentId("embroideryWorkbook/fileBlockUseSquare")),
        checklist("embroideryWorkbook/confirmTaskDone"),

        contentDisplay("embroideryWorkbook/sec3Ex1Instr4"),
        createTextInput(),
      )),
      container("embroideryWorkbook/sec3Ex2Title", List(

        contentDisplay("embroideryWorkbook/recreateShapeWithBlocksTask"),
        createRecreateShapeUploadInteraction("five_triangles"),
        contentDisplay("embroideryWorkbook/recreateShapeWithBlocksTask"),
        createRecreateShapeUploadInteraction("repeat_large"),
        contentDisplay("embroideryWorkbook/sec3Ex2Instr1"),
        createTextInput()
      )),
      container("embroideryWorkbook/sec3Ex3Title", List(

        contentDisplay("embroideryWorkbook/sec3Ex3Instr1"),
        imageResources(LanguageMapContentId("embroideryWorkbook/fileParameterCreate")),

        contentDisplay("embroideryWorkbook/sec3Ex3Instr2"),
        imageResources(LanguageMapContentId("embroideryWorkbook/fileParameterName")),

        contentDisplay("embroideryWorkbook/sec3Ex3Instr3"),
        createTextInput(),

        contentDisplay("embroideryWorkbook/recreateShapeWithBlocksTask"),
        createRecreateShapeUploadInteraction("houses_larger"),
      ))
    ))

  private lazy val fourthSection: WorkbookSection =
    section(
      "Section4",
      "embroideryWorkbook/sec4Title",
      List(
        container("embroideryWorkbook/sec4Ex1Title", List(

          contentDisplay("embroideryWorkbook/sec4Ex1Instr1"),

          contentDisplay("embroideryWorkbook/analyzeProgramTask"),
          createExploreExerciseDownloadInteraction("parameter_error"),

          contentDisplay("embroideryWorkbook/sec4Ex1Instr2"),
          createTextInput(),

          contentDisplay("embroideryWorkbook/sec4Ex1Instr3"),
          createTextInput(),

          contentDisplay("embroideryWorkbook/sec4Ex1Instr4"),
          checklist("embroideryWorkbook/confirmTaskDone"),

          contentDisplay("embroideryWorkbook/sec4Ex1Instr5"),
          createTextInput(),

          contentDisplay("embroideryWorkbook/sec4Ex1Instr6"),
          createTextInput(),
        )),
        container("embroideryWorkbook/sec4Ex2Title", List(

          contentDisplay("embroideryWorkbook/recreateShapeWithCountingTask"),
          createRecreateShapeUploadInteraction("houses_larger"),

          contentDisplay("embroideryWorkbook/recreateShapeWithCountingTask"),
          createRecreateShapeUploadInteraction("circles_larger"),
        ))
      )
    )

  private lazy val introSection: WorkbookSection =
    section(
      "SectionIntro",
      "embroideryWorkbook/sec0Title",
      List(
        container("embroideryWorkbook/sec0Ex1Title", List(
          contentDisplay("embroideryWorkbook/sec0Ex1Instr1"),
          contentDisplay("embroideryWorkbook/sec0Ex1Instr2"),
          contentDisplay("embroideryWorkbook/sec0Ex1Instr3"),
        ))
      ))

  private lazy val fifthSection: WorkbookSection =
    section(
      "Section5",
      "embroideryWorkbook/sec5Title",
      List(
        container("embroideryWorkbook/sec5Ex1Title", List(
          contentDisplay("embroideryWorkbook/sec5Ex1Instr1"),
          //HtmlButtonElement.withTextLabel(fullInfo, "embroideryWorkbook/downloadWorkbookButton", _ => DownloadHelper.downloadFromUrl("workbook.pdf", URL("https://evadid.it/edusquirrel/resources/workbookpdfs/20250402StickmaschineArbeitsheft.pdf")))
        ))
      ))

  private lazy val sixthSection: WorkbookSection =
    section(
      "Section6",
      "embroideryWorkbook/sec6Title",
      List(
        container(
          "embroideryWorkbook/sec6Ex1Title",
          List(contentDisplay("embroideryWorkbook/sec6Ex1Instr1"),
          ))
      ))

  private lazy val finalSection: WorkbookSection =
    section(
      "Section7",
      "embroideryWorkbook/sec7Title",
      List(
        container("embroideryWorkbook/sec7Ex1Title",
          List(
            contentDisplay("embroideryWorkbook/sec7Ex1Instr1"),
            contentDisplay("embroideryWorkbook/sec7Ex1Instr2"),
            contentDisplay("embroideryWorkbook/sec7Ex1Instr3"),
            contentDisplay("embroideryWorkbook/sec7Ex1Instr4"),
            createRecreateShapeUploadInteraction("empty"),
          ))
      ))

}
