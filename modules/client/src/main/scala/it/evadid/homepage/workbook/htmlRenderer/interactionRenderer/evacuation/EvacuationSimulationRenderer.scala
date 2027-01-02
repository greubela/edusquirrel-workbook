package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.evacuation

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.evacuation.EvacuationSimulationEditor
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{EvacuationExperimentFormat, State}
import it.evadid.workbook.interactions.evacuation.{EvacuationExperiment, EvacuationSimulationInteraction}

case object EvacuationSimulationRenderer extends AnswerView.Factory[EvacuationExperimentFormat.type, EvacuationSimulationInteraction] {
  override def answerView(fullInfo: FullInfo, e: EvacuationSimulationInteraction, answer: AnswerBinding[State[EvacuationExperimentFormat.type]]): AnswerView = {
    val state = answer.answer
    val preview = p(cls := "evacuation-simulation-preview", role := "status",
      text <-- state.signal.combineWith(fullInfo.signals.textSignal(LanguageMapContentId("digitalWorkbooks/evacuationSimulationPreview")))
        .map((value, template) => template.filledIn(Seq(value.floor.peopleCount.toString, value.floor.exitCount.toString, value.measurements.size.toString))))
    AnswerView.Card(LanguageMapContentId("digitalWorkbooks/evacuationSimulationTitle"), AnswerView.Preview.Shown(preview),
      () => editor(fullInfo, e, answer))
  }

  /** The exercise's editor on its `answer`, in the workbook's fullscreen and on its own page. */
  def editor(fullInfo: FullInfo, e: EvacuationSimulationInteraction, answer: AnswerBinding[EvacuationExperiment]): EvacuationSimulationEditor =
    EvacuationSimulationEditor(fullInfo, e, answer.answer)
}
