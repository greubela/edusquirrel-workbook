package it.evadid.workbook.content

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.interactions.evacuation.{EvacuationFlowInteraction, EvacuationSimulationInteraction}
import it.evadid.workbook.elements.structure.WorkbookSection

/** What the simulators' pages edit without an exercise: the grid simulator's page ([[SiteEditor.EvacuationGrid]]) one
  * free evacuation experiment on an empty floor, the flow simulator's page ([[SiteEditor.EvacuationFlow]]) one free flow
  * network, each without a task. The pages never show the workbook; it exists so that the editors keep their answers
  * (floor, settings and recorded runs; the network and its results) exactly as in a workbook (answer and history in the
  * profile).
  */
object CreateEvacuationEditorWorkbook extends WorkbookFactory {
  override val workbookId: WorkbookId = WorkbookId("EvacuationEditor")

  /** The experiment the grid simulator's page edits; its id names the saved answer. */
  val experiment: EvacuationSimulationInteraction = EvacuationSimulationInteraction(ElementId("evacuation-editor-experiment"))

  /** The network the flow simulator's page edits; its id names the saved answer. */
  val flow: EvacuationFlowInteraction = EvacuationFlowInteraction(ElementId("evacuation-editor-flow"))

  override def createWorkbook: Workbook = Workbook(workbookId,
    WorkbookMetadata(Set(User.AndreGreubel), Set(), LanguageMapContentId("editorPage/evacuationTitle"), languages),
    List(WorkbookSection.titled(ElementId("evacuation-editor"), LanguageMapContentId("editorPage/evacuationTitle"), List(experiment, flow))))
}
