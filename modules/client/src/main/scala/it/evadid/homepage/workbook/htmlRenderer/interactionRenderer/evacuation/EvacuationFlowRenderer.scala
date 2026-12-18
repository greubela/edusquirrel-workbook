package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.evacuation

import it.evadid.core.datastructures.language.WorkbookContent

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.StateHelper.StateBasedVar
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.HtmlButtonElement
import it.evadid.homepage.webElements.editor.evacuation.{EvacuationFlowCanvas, EvacuationFlowEditor, EvacuationFlowPlayer}
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.evacuation.EvacuationFlowInteraction
import it.evadid.workbook.sync.UpdateImportance.MAJOR

/** A flow evacuation scenario: the buttons opening the scenario editor and the scenario player, beside a preview of the scenario.
  * Both open in fullscreen and are created on opening, so they start from the current answer. */
case object EvacuationFlowRenderer extends LineBasedRenderingFactory[EvacuationFlowInteraction] {
  override protected def createRendering(fullInfo: FullInfo, e: EvacuationFlowInteraction): AtomarLineRendering = {
    val state = fullInfo.interactions.boundVar(e, MAJOR)

    def key(name: String) = LanguageMapContentId(s"digitalWorkbooks/$name")

    val actions = ElementCard(fullInfo, WorkbookContent(key("evacuationFlowActions")), div(cls := "editor-actions",
      HtmlButtonElement.withTextLabel(fullInfo, key("evacuationFlowOpenEditor"), _ => fullInfo.displayControl.setFullscreen(
        EvacuationFlowEditor(fullInfo, state, AnswerReset.of(fullInfo.interactions, e), e.isDisabledState.toAirstreamVar.signal))).getDomElement(),
      HtmlButtonElement.withTextLabel(fullInfo, key("evacuationFlowOpenPlayer"),
        _ => fullInfo.displayControl.setFullscreen(EvacuationFlowPlayer(fullInfo, e, state.now()))).getDomElement()))
    val preview = ElementCard.preview(fullInfo, WorkbookContent(key("evacuationFlowPreview")), div(cls := "evacuation-flow-preview",
      EvacuationFlowCanvas(state.signal, identity, (canvas, scenario) => EvacuationFlowCanvas.drawGraph(canvas, scenario.graph)),
      p(role := "status", text <-- state.signal.map(_.graph).combineWith(fullInfo.signals.textSignal(key("evacuationFlowSummary"))).map((graph, template) =>
        template.replace("{routers}", graph.nodesList.size.toString).replace("{people}", graph.peopleCount.toString)
          .replace("{exits}", graph.exitCount.toString)))))
    AtomarLineRendering.cardLine(fullInfo, e, List(actions, preview))
  }
}
