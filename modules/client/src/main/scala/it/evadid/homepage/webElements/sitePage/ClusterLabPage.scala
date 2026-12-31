package it.evadid.homepage.webElements.sitePage

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.clustering.ClusterLabEditor
import it.evadid.workbook.content.{ClusterLabMode, SiteEditor}
import it.evadid.workbook.interactions.clustering.ClusterExperiment

/** The cluster lab ([[SitePage.free]]): change a data set, cluster it and analyse the result, on one experiment that
  * lasts as long as the page is open. `mode` shows only one of its modes.
  */
object ClusterLabPage {
  def apply(fullInfo: FullInfo, mode: Option[ClusterLabMode]): HtmlElement =
    SitePage.free(fullInfo, SiteEditor.ClusterLab, missing = false, ClusterLabEditor(fullInfo, Var(ClusterExperiment.initial), mode))
}
