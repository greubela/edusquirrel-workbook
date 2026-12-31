package it.evadid.homepage.webElements.editorPage

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.evacuation.EvacuationFlowRenderer
import it.evadid.homepage.workbook.htmlRenderer.AnswerBinding
import it.evadid.workbook.content.{CreateEvacuationEditorWorkbook, SimulatorMode, SiteEditor}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.sync.UpdateImportance

/** The flow simulator (evacuationFlow) as a tool of its own without an exercise ([[EditorPage.free]]): build a network
  * of rooms, exits and connections and play how it evacuates, on the network of [[CreateEvacuationEditorWorkbook]], so
  * that it keeps it and its results as in a workbook. `mode` shows only building or simulating it.
  */
object EvacuationFlowPage {
  def apply(fullInfo: FullInfo, missing: Boolean, mode: Option[SimulatorMode]): HtmlElement = {
    val flow = CreateEvacuationEditorWorkbook.flow
    EditorPage.free(fullInfo, SiteEditor.EvacuationFlow, "evacuationFlowTitle", missing,
      EvacuationFlowRenderer.editor(fullInfo, flow, AnswerBinding.page(fullInfo, flow, UpdateImportance.MAJOR), mode))
  }
}
