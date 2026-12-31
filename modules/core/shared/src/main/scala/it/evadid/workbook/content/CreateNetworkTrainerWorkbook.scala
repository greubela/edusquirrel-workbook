package it.evadid.workbook.content

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, WorkbookId}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.interactions.network.NetworkTrainingInteraction
import it.evadid.workbook.session.user.User

/** What the network trainer's page ([[SiteEditor.NetworkTrainer]]) edits without an exercise: one free network without a
  * goal. The page never shows the workbook; it exists so that the page keeps the network exactly as in a workbook
  * (answer and history in the profile).
  */
object CreateNetworkTrainerWorkbook extends WorkbookFactory {
  override val workbookId: WorkbookId = WorkbookId("NetworkTrainer")

  /** The network the page edits; its id names the saved answer. */
  val training: NetworkTrainingInteraction = NetworkTrainingInteraction(ElementId("network-trainer-network"))

  override def createWorkbook: Workbook = {
    val title: LanguageMapContentId = SiteEditor.NetworkTrainer.title
    workbook(title, List(WorkbookSection.titled(ElementId("network-trainer"), title, List(training))), User.AndreGreubel)
  }
}
