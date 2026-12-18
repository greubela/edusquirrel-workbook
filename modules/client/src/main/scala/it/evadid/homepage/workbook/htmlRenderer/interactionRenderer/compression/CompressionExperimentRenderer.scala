package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.compression


import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.editor.compression.{CompressionEditor, CompressionActivitiesEditor, CompressionExperimentView}
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.compression.{CompressionExperimentInteraction, EthicalReflection, PreviousAnswer, WrittenAnswer}
import it.evadid.workbook.sync.UpdateImportance

case object CompressionExperimentRenderer extends LineBasedRenderingFactory[CompressionExperimentInteraction] {
  override protected def createRendering(fullInfo: FullInfo, e: CompressionExperimentInteraction): AtomarLineRendering = {
    val state = fullInfo.interactions.boundVar(e, UpdateImportance.MAJOR)
    e.initial match {
      case _: WrittenAnswer | _: EthicalReflection | _: PreviousAnswer =>
        return AtomarLineRendering.basicLine(fullInfo, e, CompressionActivitiesEditor(fullInfo, state, e.initial).getDomElement(), "compression-inline")
      case _ => ()
    }
    AtomarLineRendering.editorCardLine(fullInfo, e, e.title,
      div(cls := "compression-preview", p(role := "status", text <-- CompressionExperimentView.summary(fullInfo, state.signal))),
      () => CompressionEditor(fullInfo, state, e.initial, AnswerReset.of(fullInfo.interactions, e)))
  }
}
