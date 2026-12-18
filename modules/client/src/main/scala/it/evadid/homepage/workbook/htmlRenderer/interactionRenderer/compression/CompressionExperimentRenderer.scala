package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.compression

import it.evadid.core.datastructures.language.WorkbookContent

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.core.datastructures.state.StateHelper.StateBasedVar
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.basic.HtmlButtonElement
import it.evadid.homepage.webElements.editor.compression.{CompressionEditor, CompressionActivitiesEditor, CompressionExperimentView}
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.workbook.interactions.compression.{CompressionExperimentInteraction, EthicalReflection, PreviousAnswer, WrittenAnswer}
import it.evadid.workbook.sync.UpdateImportance

case object CompressionExperimentRenderer extends LineBasedRenderingFactory[CompressionExperimentInteraction] {
  override protected def createRendering(fullInfo: FullInfo, e: CompressionExperimentInteraction): AtomarLineRendering = {
    val state = fullInfo.interactions.boundVar(e, UpdateImportance.MAJOR)
    e.initial match {
      case _: WrittenAnswer | _: EthicalReflection | _: PreviousAnswer =>
        return AtomarLineRendering.basicLine(fullInfo, e, CompressionActivitiesEditor(fullInfo, state, e.initial, e.isDisabledState.toAirstreamVar.signal).getDomElement(), "compression-inline")
      case _ => ()
    }
    val open = HtmlButtonElement.withTextLabel(fullInfo, LanguageMapContentId("compressionWorkbook/openExperiment"), _ =>
      fullInfo.displayControl.setFullscreen(CompressionEditor(fullInfo, state, e.initial, AnswerReset.of(fullInfo.interactions, e), e.isDisabledState.toAirstreamVar.signal)))
    val preview = div(cls := "compression-preview", p(role := "status", text <-- CompressionExperimentView.summary(fullInfo, state.signal)), open.getDomElement())
    AtomarLineRendering.cardLine(fullInfo, e, List(ElementCard(fullInfo, WorkbookContent(e.title), preview)))
  }
}
