package it.evadid.homepage.webElements.sitePage

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.AnswerBinding
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.clustering.ClusteringRenderer
import it.evadid.workbook.content.{ClusterLabMode, CreateClusterLabEditorWorkbook, SiteEditor}
import it.evadid.workbook.sync.UpdateImportance

/** The cluster lab as a tool of its own without an exercise ([[SitePage.free]]): change a data set, cluster it with
  * k-means and analyse the result, on the clustering of [[CreateClusterLabEditorWorkbook]], so that it keeps it as in a
  * workbook. `mode` shows only one of its modes.
  */
object ClusterLabPage {
  def apply(fullInfo: FullInfo, missing: Boolean, mode: Option[ClusterLabMode]): HtmlElement = {
    val clustering = CreateClusterLabEditorWorkbook.clustering
    SitePage.free(fullInfo, SiteEditor.ClusterLab, missing,
      ClusteringRenderer.editor(fullInfo, AnswerBinding.page(fullInfo, clustering, UpdateImportance.MAJOR), mode))
  }
}
