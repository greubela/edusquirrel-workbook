package it.evadid.homepage.webElements.sitePage

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.AnswerBinding
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.network.NetworkTrainingRenderer
import it.evadid.workbook.content.{CreateNetworkTrainerWorkbook, SiteEditor}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.sync.UpdateImportance

/** The network trainer as a tool of its own without an exercise ([[SitePage.free]]): change, train and test a network on
  * any images, on the network of [[CreateNetworkTrainerWorkbook]], so that the page keeps it as in a workbook.
  */
object NetworkTrainerPage {
  def apply(fullInfo: FullInfo, missing: Boolean): HtmlElement = {
    val training = CreateNetworkTrainerWorkbook.training
    SitePage.free(fullInfo, SiteEditor.NetworkTrainer, missing,
      NetworkTrainingRenderer.editor(fullInfo, training, AnswerBinding.page(fullInfo, training, UpdateImportance.MAJOR)))
  }
}
