package it.evadid.homepage.webElements.editorPage

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.evacuation.EvacuationSimulationEditor
import it.evadid.workbook.content.{CreateEvacuationEditorWorkbook, SimulatorMode, SiteEditor}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.sync.UpdateImportance

/** The grid simulator (evacuationGrid) as a tool of its own without an exercise ([[EditorPage.free]]): build a floor,
  * place people and exits, simulate and record runs, on the experiment of [[CreateEvacuationEditorWorkbook]], so that
  * it keeps them as in a workbook. `mode` shows only building or simulating it.
  */
object EvacuationGridPage {
  def apply(fullInfo: FullInfo, missing: Boolean, mode: Option[SimulatorMode]): HtmlElement = {
    val experiment = CreateEvacuationEditorWorkbook.experiment
    EditorPage.free(fullInfo, SiteEditor.EvacuationGrid, "evacuationGridTitle", missing,
      EvacuationSimulationEditor(fullInfo, fullInfo.interactions.boundVar(experiment, UpdateImportance.MAJOR), experiment.initial, mode))
  }
}
