package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.evacuation

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.state.StateHelper.StateBasedVar
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.evacuation.EvacuationSimulationEditor
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.evacuation.EvacuationSimulationInteraction
import it.evadid.workbook.sync.UpdateImportance.MAJOR

case object EvacuationSimulationRenderer extends LineBasedRenderingFactory[EvacuationSimulationInteraction] {
  override protected def createRendering(fullInfo: FullInfo, e: EvacuationSimulationInteraction): AtomarLineRendering = {
    val state = fullInfo.interactions.boundVar(e, MAJOR)
    val preview = p(cls := "evacuation-simulation-preview", role := "status",
      text <-- state.signal.combineWith(fullInfo.signals.textSignal(LanguageMapContentId("digitalWorkbooks/evacuationSimulationPreview")))
        .map((value, template) => template.filledIn(Seq(value.floor.peopleCount.toString, value.floor.exitCount.toString, value.measurements.size.toString))))
    AtomarLineRendering.editorCardLine(fullInfo, e, LanguageMapContentId("digitalWorkbooks/evacuationSimulationTitle"), preview,
      () => EvacuationSimulationEditor(fullInfo, state, e.initial, e.isDisabledState.toAirstreamVar.signal))
  }
}
