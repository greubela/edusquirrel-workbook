package it.evadid.homepage.control.startup

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp
import it.evadid.homepage.webElements.basic.FullscreenDialog
import it.evadid.homepage.webElements.editorPage.EditorPage
import it.evadid.homepage.workbook.htmlRenderer.controlElements.ClassOverview
import it.evadid.workbook.content.{ClassOverviewAddress, SiteRoute, SingleExercise}
import org.scalajs.dom

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Startup of the class overview's page (`homepage/tool/class-overview?workbook=…`, [[ClassOverviewAddress]]): it
  * opens the workbook its query names without showing it, restores the browser's login and shows the [[ClassOverview]]
  * in the frame of the editor pages ([[EditorPage]]), leading back to the workbook. Editors opened from it show in full
  * screen as on the workbook's page. Without a known workbook it goes on to the catalogue.
  */
object ClassOverviewStartup {
  def init(): Unit = {
    val fullInfo = HtmlFullWorkbookApp.fullInfo
    val logger = fullInfo.loggerSystemInfo.contentControlLogger
    val name = EditorPageStartup.parameter(SingleExercise.WorkbookParameter).map(_.trim)
    ClassOverviewAddress.workbook(EditorPageStartup.parameter).zip(name) match {
      case None => dom.window.location.replace(SitePages.url(SiteRoute.Catalogue.href))
      case Some((factory, id)) =>
        val workbook = factory.createEverything
        fullInfo.workbookNavigationControl.changeWorkbook(Some(workbook))
        HomepageStartupLogic.renderElementIntoApp(logger, EditorPage(fullInfo, SiteRoute.Workbook(id).href,
          EditorPage.label(fullInfo, "backToWorkbook"), fullInfo.signals.textSignal(workbook.loadedWorkbook.metadata.workbookTitle), Nil,
          div(cls := "class-overview-page", ClassOverview(fullInfo, workbook.loadedWorkbook).getDomElement(), FullscreenDialog.ofPage(fullInfo))))
        HomepageStartupLogic.startLanguages()
        fullInfo.userSessionControl.tryAutoLogin().failed.foreach(err => logger.logWarn(s"Class overview without login: ${err.getMessage}"))
    }
  }
}
