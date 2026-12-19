package it.evadid.homepage.control.startup

import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp
import it.evadid.homepage.webElements.evaEditorPage.EvaEditorPage
import it.evadid.workbook.content.{CreateEvaEditorWorkbook, SingleExercise}
import org.scalajs.dom
import org.scalajs.dom.URLSearchParams

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Startup of the Eva page (`homepage/evaEditor`, [[EvaEditorPage]]): it opens, without showing it, the workbook of the
  * exercise the page's query names ([[SingleExercise]]) or else [[CreateEvaEditorWorkbook]], and shares preheating,
  * mounting and language startup with [[HomepageStartupLogic]]. It shows no login: the browser's profile is restored as
  * on a workbook page; without any, an anonymous local profile is created, so the answer is kept in this browser (an
  * exercise's answer is the one its workbook shows). A profile that cannot be restored (an expired online login) is left to the
  * workbook's login page; the page then keeps nothing.
  */
object EvaEditorPageStartup {
  /** The page's container id. */
  val Root = "evaEditorPage"

  def isThisPage: Boolean = dom.document.getElementById(Root) != null

  def init(): Unit = {
    val fullInfo = HtmlFullWorkbookApp.fullInfo
    val logger = fullInfo.loggerSystemInfo.contentControlLogger
    HomepageStartupLogic.preheat()
    val query = new URLSearchParams(dom.window.location.search)
    val address = SingleExercise.Address.fromQuery(name => Option(query.get(name)))
    val found = address.flatMap(SingleExercise.find)
    fullInfo.workbookNavigationControl.changeWorkbook(Some(found.fold(CreateEvaEditorWorkbook.createEverything)(_.workbook)))
    HomepageStartupLogic.renderElementIntoApp(logger, new EvaEditorPage(fullInfo, found.toRight(address)).getDomElement())
    HomepageStartupLogic.startLanguages(logger)
    val sessions = fullInfo.userSessionControl
    sessions.tryAutoLogin().recoverWith { case _ if sessions.loginIdentity.now().isEmpty =>
      sessions.tryLocalRegistration(None, None)
    }.failed.foreach(err => logger.logWarn(s"Eva page keeps no program: ${err.getMessage}"))
  }
}
