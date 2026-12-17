package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.StateHelper.StateBasedVar
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.HtmlButtonElement
import it.evadid.homepage.webElements.editor.evacuation.{EvacuationGraphCanvas, EvacuationGraphEditor, EvacuationGraphPlayer}
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.evacuation.EvacuationGraphInteraction
import it.evadid.workbook.sync.UpdateImportance.MAJOR

/** EVA1's graph scenario: the buttons opening the scenario editor and the scenario player, beside a preview of the scenario.
  * Both open in fullscreen and are created on opening, so they start from the current answer. */
case object EvacuationGraphRenderer extends LineBasedRenderingFactory[EvacuationGraphInteraction] {
  override protected def createRendering(fullInfo: FullInfo, e: EvacuationGraphInteraction): AtomarLineRendering = {
    val state = fullInfo.interactions.boundVar(e, MAJOR)

    def key(name: String) = LanguageMapContentId(s"digitalWorkbooks/$name")

    val actions = ElementCard(fullInfo, key("evacuationGraphActions"), div(cls := "editor-actions",
      HtmlButtonElement.withTextLabel(fullInfo, key("evacuationGraphOpenEditor"), _ => fullInfo.displayControl.setFullscreen(
        EvacuationGraphEditor(fullInfo, state, e.initial, e.isDisabledState.toAirstreamVar.signal))).getDomElement(),
      HtmlButtonElement.withTextLabel(fullInfo, key("evacuationGraphOpenPlayer"),
        _ => fullInfo.displayControl.setFullscreen(EvacuationGraphPlayer(fullInfo, state.now()))).getDomElement()))
    val preview = ElementCard(fullInfo, key("evacuationGraphPreview"), div(cls := "evacuation-graph-preview",
      EvacuationGraphCanvas(state.signal, EvacuationGraphCanvas.drawGraph),
      p(role := "status", text <-- state.signal.combineWith(fullInfo.signals.textSignal(key("evacuationGraphSummary"))).map((graph, template) =>
        template.replace("{routers}", graph.nodesList.size.toString).replace("{people}", graph.peopleCount.toString)
          .replace("{exits}", graph.exitCount.toString)))))
    AtomarLineRendering.cardLine(fullInfo, e, List(actions, preview))
  }
}
