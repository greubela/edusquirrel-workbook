package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import it.evadid.workbook.abstractions.InteractionEditorLabel

import it.evadid.homepage.control.model.FullInfo

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.basic.HtmlImageElement
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.*
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleStitchRecreateShapeInteractionLegacy

object HtmlTurtleStitchRecreateShapeRendererLegacy extends LineBasedRenderingFactory[TurtleStitchRecreateShapeInteractionLegacy] {

  override protected def createRendering(fullInfo: FullInfo, workbookElement: TurtleStitchRecreateShapeInteractionLegacy): AtomarLineRendering = {

    val imageToRecreate = fullInfo.contentControl.fileFactory.relativeToTechnicalResources(workbookElement.filenameRelToResources)

    AtomarLineRendering.cardLine(fullInfo, workbookElement, List(
      ElementCard(
        fullInfo, InteractionEditorLabel.TurtleStitch("Expected"),
        HtmlImageElement(fullInfo, imageToRecreate).getDomElement()
      ),
      ElementCard(
        fullInfo, InteractionEditorLabel.TurtleStitch("UploadTitle"),
        HtmlTurtleStitchRendererHelper.renderUploadButton(fullInfo, workbookElement)
      ),
      ElementCard(
        fullInfo, InteractionEditorLabel.TurtleStitch("UploadedProject"),
        List(
          HtmlTurtleStitchRendererHelper.renderProjectPreviewImage(fullInfo, workbookElement),
          HtmlTurtleStitchRendererHelper.renderDownloadButton(fullInfo, InteractionEditorLabel.TurtleStitch("RedownloadProgram"), workbookElement)
        )
      )
    )
    )


  }
}
