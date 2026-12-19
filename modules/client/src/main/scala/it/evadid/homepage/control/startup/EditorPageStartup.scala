package it.evadid.homepage.control.startup

import com.raquo.laminar.api.L.Element
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp
import it.evadid.workbook.session.AllWorkbookInfo

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** What the pages that show one editor on its own share ([[EvaEditorPageStartup]], [[EvacuationEditorPageStartup]]):
  * they open `workbook` without showing it, mount `page` and show no login. The browser's profile is restored as on a
  * workbook page; without any, an anonymous local profile is created, so the answer is kept in this browser. A profile
  * that cannot be restored (an expired online login) is left to the workbook's login page; the page then keeps nothing.
  */
object EditorPageStartup {
  def init(workbook: AllWorkbookInfo, page: FullInfo => Element): Unit = {
    val fullInfo = HtmlFullWorkbookApp.fullInfo
    val logger = fullInfo.loggerSystemInfo.contentControlLogger
    fullInfo.workbookNavigationControl.changeWorkbook(Some(workbook))
    HomepageStartupLogic.renderElementIntoApp(logger, page(fullInfo))
    HomepageStartupLogic.startLanguages(logger)
    val sessions = fullInfo.userSessionControl
    sessions.tryAutoLogin().recoverWith { case _ if sessions.loginIdentity.now().isEmpty =>
      sessions.tryLocalRegistration(None, None)
    }.failed.foreach(err => logger.logWarn(s"Editor page keeps no answer: ${err.getMessage}"))
  }
}
