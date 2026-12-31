package it.evadid.homepage.control.startup

import com.raquo.laminar.api.L.Element
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp
import it.evadid.homepage.webElements.sitePage.SingleExercisePage
import it.evadid.workbook.content.{SingleExercise, SiteEditor}
import it.evadid.workbook.session.AllWorkbookInfo
import org.scalajs.dom
import org.scalajs.dom.URLSearchParams

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** What the pages that show one editor on its own share ([[SiteEditor]]): they show the exercise their query names
  * ([[SingleExercise]], [[SingleExercisePage]]) or else their free editor, open its workbook without showing it, and show
  * no login. The browser's profile is restored as on a workbook page; without any, an anonymous local profile is
  * created, so the answer is kept in this browser. A profile that cannot be restored (an expired online login) is left
  * to the workbook's login page; the page then keeps nothing.
  */
object EditorPageStartup {
  /** One of the page's query parameters. */
  def parameter(name: String): Option[String] = Option(new URLSearchParams(dom.window.location.search).get(name))

  /** Starts `editor`'s page: the exercise its query names, or else `freePage` on the workbook `free`; `freePage` learns
    * whether the query named an exercise that was not found.
    */
  def start(editor: SiteEditor, free: => AllWorkbookInfo, freePage: (FullInfo, Boolean) => Element): Unit =
    SingleExercise.ofPage(editor, parameter) match {
      case Right(found) => init(found.workbook, SingleExercisePage(_, found))
      case Left(address) => init(free, freePage(_, address.nonEmpty))
    }

  /** Starts a page whose editor saves nothing (the workbook editor, the cluster lab): it opens no workbook and signs
    * nobody in.
    */
  def withoutAnswers(page: FullInfo => Element): Unit = show(HtmlFullWorkbookApp.fullInfo, page)

  private def show(fullInfo: FullInfo, page: FullInfo => Element): Unit = {
    HomepageStartupLogic.renderElementIntoApp(fullInfo.loggerSystemInfo.contentControlLogger, page(fullInfo))
    HomepageStartupLogic.startLanguages()
  }

  private def init(workbook: AllWorkbookInfo, page: FullInfo => Element): Unit = {
    val fullInfo = HtmlFullWorkbookApp.fullInfo
    val logger = fullInfo.loggerSystemInfo.contentControlLogger
    fullInfo.workbookNavigationControl.changeWorkbook(Some(workbook))
    show(fullInfo, page)
    val sessions = fullInfo.userSessionControl
    sessions.tryAutoLogin().recoverWith { case _ if sessions.loginIdentity.now().isEmpty =>
      sessions.tryLocalRegistration(None, None)
    }.failed.foreach(err => logger.logWarn(s"Editor page keeps no answer: ${err.getMessage}"))
  }
}
