package it.evadid.homepage.control.startup

import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp
import it.evadid.homepage.webElements.workbookEditor.WorkbookEditorPage

/** Startup of the workbook editor (`homepage/editor/workbook`, [[WorkbookEditorPage]]), which signs nobody in, so the
  * workbook it previews saves no answers: it shares preheating, mounting and language startup with
  * [[HomepageStartupLogic]].
  */
object WorkbookEditorStartup {
  def init(): Unit = {
    val fullInfo = HtmlFullWorkbookApp.fullInfo
    val logger = fullInfo.loggerSystemInfo.contentControlLogger
    HomepageStartupLogic.renderElementIntoApp(logger, new WorkbookEditorPage(fullInfo).getDomElement())
    HomepageStartupLogic.startLanguages(logger)
  }
}
