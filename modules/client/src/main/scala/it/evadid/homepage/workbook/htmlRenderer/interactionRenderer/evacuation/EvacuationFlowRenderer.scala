package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.evacuation

import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.workbook.content.SimulatorMode

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.evacuation.{EvacuationFlowCanvas, EvacuationFlowSimulator}
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.TaskEditorShell
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.evacuation.{EvacuationFlowInteraction, EvacuationFlowScenario}
import it.evadid.workbook.sync.UpdateImportance.MAJOR

/** A flow evacuation scenario: its preview with the button opening the flow simulator beside the task, in fullscreen;
  * it is created on opening, so it starts from the current answer. */
case object EvacuationFlowRenderer extends LineBasedRenderingFactory[EvacuationFlowInteraction] {
  override protected def createRendering(fullInfo: FullInfo, e: EvacuationFlowInteraction): AtomarLineRendering = {
    val state = fullInfo.interactions.boundVar(e, MAJOR)

    val preview = div(cls := "evacuation-flow-preview",
      EvacuationFlowCanvas(state.signal, identity, (canvas, scenario) => EvacuationFlowCanvas.drawGraph(canvas, scenario.graph)),
      p(role := "status", text <-- state.signal.map(_.graph).combineWith(fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowSummary"))).map((graph, template) =>
        template.filledIn(Seq(graph.nodesList.size.toString, graph.peopleCount.toString, graph.exitCount.toString)))))
    val editing = AtomarLineRendering.editorCard(fullInfo, e, DigitalWorkbooks("evacuationFlowPreview"), preview,
      () => TaskEditorShell.of(fullInfo, e, editor(fullInfo, e, state, None)))
    AtomarLineRendering.cardLine(fullInfo, e, List(editing))
  }

  /** The exercise's editor on its answer `state`, in the workbook's fullscreen and on its own page. */
  def editor(fullInfo: FullInfo, e: EvacuationFlowInteraction, state: Var[EvacuationFlowScenario],
      mode: Option[SimulatorMode]): EvacuationFlowSimulator =
    EvacuationFlowSimulator(fullInfo, e, state, AnswerReset.of(fullInfo.interactions, e), mode)
}
