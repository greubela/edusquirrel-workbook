package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.neuron

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.homepage.webElements.editor.neuron.ThresholdNeuronEditor
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.neuron.ThresholdNeuronInteraction
import it.evadid.workbook.sync.UpdateImportance

case object ThresholdNeuronRenderer extends LineBasedRenderingFactory[ThresholdNeuronInteraction] {
  override protected def createRendering(fullInfo: FullInfo, e: ThresholdNeuronInteraction): AtomarLineRendering = {
    val state = fullInfo.interactions.boundVar(e, UpdateImportance.MAJOR)
    val summary = p(cls := "neuron-preview", role := "status", text <-- state.signal.map(p => e.matches(p).count(identity))
      .combineWith(fullInfo.signals.textSignal(LanguageMapContentId("digitalWorkbooks/neuronProgress")))
      .map((count, text) => text.filledIn(Seq(count.toString, e.examples.size.toString))))
    AtomarLineRendering.editorCardLine(fullInfo, e, LanguageMapContentId("digitalWorkbooks/neuronTitle"), summary,
      () => ThresholdNeuronEditor(fullInfo, state, e.inputLabels, e.examples, AnswerReset.of(fullInfo.interactions, e)))
  }
}
