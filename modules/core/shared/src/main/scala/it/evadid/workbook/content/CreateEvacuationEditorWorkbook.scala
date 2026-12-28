package it.evadid.workbook.content

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.interactions.evacuation.EvacuationSimulationInteraction

/** What the evacuation page ([[SiteEditor.Evacuation]]) edits: one free evacuation experiment on an empty floor, the
  * simulation editor of the evacuation workbook without a task. The page never shows the workbook; it exists so that the
  * editor keeps the floor, the settings and the recorded runs exactly as in a workbook (answer and history in the
  * profile).
  */
object CreateEvacuationEditorWorkbook extends WorkbookFactory {
  override val workbookId: WorkbookId = WorkbookId("EvacuationEditor")

  /** The experiment the page edits; its id names the saved answer. */
  val experiment: EvacuationSimulationInteraction = EvacuationSimulationInteraction(ElementId("evacuation-editor-experiment"))

  override def createWorkbook: Workbook = Workbook(workbookId,
    WorkbookMetadata(Set(User.AndreGreubel), Set(), LanguageMapContentId("editorPage/evacuationTitle"), languages),
    List(section(ElementId("evacuation-editor"), "editorPage/evacuationTitle", List(experiment))))
}
