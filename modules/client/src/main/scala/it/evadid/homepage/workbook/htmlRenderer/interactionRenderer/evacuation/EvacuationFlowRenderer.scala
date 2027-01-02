package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.evacuation

import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.workbook.content.SimulatorMode

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.evacuation.{EvacuationFlowCanvas, EvacuationFlowSimulator}
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{EvacuationFlowInteractionFormat, State}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.evacuation.{EvacuationFlowInteraction, EvacuationFlowScenario}

/** A flow evacuation scenario: its preview with the button opening the flow simulator beside the task, in fullscreen;
  * it is created on opening, so it starts from the current answer. */
case object EvacuationFlowRenderer extends AnswerView.Factory[EvacuationFlowInteractionFormat.type, EvacuationFlowInteraction] {
  override def answerView(fullInfo: FullInfo, e: EvacuationFlowInteraction, answer: AnswerBinding[State[EvacuationFlowInteractionFormat.type]]): AnswerView = {
    val state = answer.answer

    val preview = div(cls := "evacuation-flow-preview",
      EvacuationFlowCanvas(state.signal, identity, (canvas, scenario) => EvacuationFlowCanvas.drawGraph(canvas, scenario.graph)),
      p(role := "status", text <-- state.signal.map(_.graph).combineWith(fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowSummary"))).map((graph, template) =>
        template.filledIn(Seq(graph.nodesList.size.toString, graph.peopleCount.toString, graph.exitCount.toString)))))
    AnswerView.Card(DigitalWorkbooks("evacuationFlowPreview"), AnswerView.Preview.Shown(preview), () => editor(fullInfo, e, answer, None))
  }

  /** The exercise's editor on its `answer`, in the workbook's fullscreen and on its own page. */
  def editor(fullInfo: FullInfo, e: EvacuationFlowInteraction, answer: AnswerBinding[EvacuationFlowScenario],
      mode: Option[SimulatorMode]): EvacuationFlowSimulator =
    EvacuationFlowSimulator(fullInfo, e, answer.answer, answer.reset, mode)
}
