package it.evadid.homepage.control.startup

import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp
import it.evadid.homepage.webElements.workbookEditor.WorkbookEditorPage
import org.scalajs.dom

/** Startup of the workbook editor (`homepage/workbookEditor`, [[WorkbookEditorPage]]), which signs nobody in, so the
  * workbook it previews saves no answers: it shares preheating, mounting and language startup with
  * [[HomepageStartupLogic]].
  */
object WorkbookEditorStartup {
  /** The page's container id. */
  val Root = "workbookEditor"

  def isThisPage: Boolean = dom.document.getElementById(Root) != null

  def init(): Unit = {
    val fullInfo = HtmlFullWorkbookApp.fullInfo
    val logger = fullInfo.loggerSystemInfo.contentControlLogger
    HomepageStartupLogic.preheat()
    HomepageStartupLogic.renderElementIntoApp(logger, new WorkbookEditorPage(fullInfo).getDomElement())
    HomepageStartupLogic.startLanguages(logger)
  }
}
