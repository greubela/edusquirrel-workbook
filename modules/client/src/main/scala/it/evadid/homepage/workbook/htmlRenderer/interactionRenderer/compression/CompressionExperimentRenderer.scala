package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.compression


import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.editor.compression.{CompressionEditor, CompressionActivitiesEditor, CompressionExperimentView}
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.TaskEditorShell
import it.evadid.workbook.interactions.compression.*
import it.evadid.workbook.sync.UpdateImportance

/** Where an experiment is worked on, following the original edition: written answers and most experiments in the line;
  * the run-length and image-block experiments in the line and, with more room, in the fullscreen editor; the storage
  * simulators only in the fullscreen editor, behind a card. Line and fullscreen are one view ([[CompressionEditor]])
  * built anew for each place, on the same answer.
  */
case object CompressionExperimentRenderer extends LineBasedRenderingFactory[CompressionExperimentInteraction] {
  override protected def createRendering(fullInfo: FullInfo, e: CompressionExperimentInteraction): AtomarLineRendering = {
    val state = fullInfo.interactions.boundVar(e, UpdateImportance.MAJOR)

    def editor(): CompressionEditor = CompressionEditor(fullInfo, state, e.initial, AnswerReset.of(fullInfo.interactions, e))

    e.initial match {
      case _: WrittenAnswer | _: EthicalReflection | _: PreviousAnswer =>
        AtomarLineRendering.basicLine(fullInfo, e, CompressionActivitiesEditor(fullInfo, state, e.initial).getDomElement(), "compression-inline")
      case _: FileSimulation =>
        AtomarLineRendering.editorCardLine(fullInfo, e, e.title,
          div(cls := "compression-preview", p(role := "status", text <-- CompressionExperimentView.summary(fullInfo, state.signal)),
            child.maybe <-- state.signal.map {
              case files: FileSimulation => Some(CompressionActivitiesEditor(fullInfo, state, e.initial).treemap(files, editable = false))
              case _ => None
            }),
          () => editor())
      case _: RunLengthText | _: ImageBlocks =>
        AtomarLineRendering.basicLine(fullInfo, e, div(editor().getDomElement(),
          AtomarLineRendering.editorActions(fullInfo, e, () => TaskEditorShell.of(fullInfo, e, editor()))), "compression-inline")
      case _ =>
        AtomarLineRendering.basicLine(fullInfo, e, editor().getDomElement(), "compression-inline")
    }
  }
}
