package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.neuron

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.workbook.abstractions.InteractionEditorLabel

import it.evadid.homepage.webElements.editor.neuron.ThresholdNeuronEditor
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{ThresholdNeuronInteractionFormat, State}
import it.evadid.workbook.interactions.neuron.ThresholdNeuronInteraction

case object ThresholdNeuronRenderer extends AnswerView.Factory[ThresholdNeuronInteractionFormat.type, ThresholdNeuronInteraction] {
  override def answerView(fullInfo: FullInfo, e: ThresholdNeuronInteraction, answer: AnswerBinding[State[ThresholdNeuronInteractionFormat.type]]): AnswerView = {
    val state = answer.answer
    val summary = p(cls := "neuron-preview", role := "status", text <-- state.signal.map(p => e.matches(p).count(identity))
      .combineWith(fullInfo.signals.textSignal(InteractionEditorLabel.NeuronEditor("Progress")))
      .map((count, text) => text.filledIn(Seq(count.toString, e.examples.size.toString))))
    AnswerView.Card(InteractionEditorLabel.NeuronEditor("Title"), AnswerView.Preview.Shown(summary),
      () => ThresholdNeuronEditor(fullInfo, state, e.inputLabels, e.examples, answer.reset))
  }
}
