package it.evadid.homepage.webElements.editorPage

import it.evadid.homepage.workbook.htmlRenderer.controlElements.SettingsSideTab
import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.EditorShell
import it.evadid.homepage.webElements.editor.evacuation.EvacuationSimulationEditor
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.content.{CreateEvacuationEditorWorkbook, SiteRoute}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.sync.UpdateImportance

/** The evacuation workbook's simulation editor as a tool of its own ([[EditorPage]]): build a floor, place people and
  * exits, simulate and record runs, on the experiment of [[CreateEvacuationEditorWorkbook]], so that it keeps them as in
  * a workbook, but as no task: its shell has no task or grading tab.
  */
final class EvacuationEditorPage(fullInfo: FullInfo) extends HtmlAppElement {
  override def getDomElement(): Element = {
    val experiment = CreateEvacuationEditorWorkbook.experiment
    val editor = EvacuationSimulationEditor(fullInfo, fullInfo.interactions.boundVar(experiment, UpdateImportance.MAJOR), experiment.initial)
    EditorPage(fullInfo, SiteRoute.Catalogue.href, EditorPage.label(fullInfo, "back"), EditorPage.label(fullInfo, "evacuationTitle"), Nil,
      EditorShell(editor, None, Nil, Some(SettingsSideTab(fullInfo)), fullInfo.signals.textSignal(InteractionEditorLabel.Editor("SidePanelTabs")), None).getDomElement())
  }
}
