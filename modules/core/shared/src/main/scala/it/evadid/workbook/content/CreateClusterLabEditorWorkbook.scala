package it.evadid.workbook.content

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, WorkbookId}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.interactions.clustering.{ClusterDataset, ClusterExample, ClusteringAnswer, ClusteringInteraction}
import it.evadid.workbook.session.user.User

/** What the cluster lab's page ([[SiteEditor.ClusterLab]]) edits without an exercise: one free clustering, starting on
  * the smiley example without centres. The page never shows the workbook; it exists so that the editor keeps its answer
  * exactly as in a workbook (answer and history in the profile).
  */
object CreateClusterLabEditorWorkbook extends WorkbookFactory {
  override val workbookId: WorkbookId = WorkbookId("ClusterLabEditor")

  /** The clustering the page edits; its id names the saved answer. */
  val clustering: ClusteringInteraction =
    ClusteringInteraction(ElementId("cluster-lab-editor"), ClusteringAnswer(ClusterDataset.Example(ClusterExample.Smiley)))

  override def createWorkbook: Workbook = {
    val title = SiteEditor.ClusterLab.title
    workbook(title, List(WorkbookSection.titled(ElementId("cluster-lab-editor-section"), title, List(clustering))), User.AndreGreubel)
  }
}
