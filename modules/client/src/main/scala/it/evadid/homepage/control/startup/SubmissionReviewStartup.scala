package it.evadid.homepage.control.startup

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp
import it.evadid.homepage.webElements.review.SubmissionReviewPage
import org.scalajs.dom

/** Startup of the grading page (`homepage/submissionReview`, [[SubmissionReviewPage]]), which opens no workbook and
  * signs nobody in: it shares preheating, mounting and language startup with [[HomepageStartupLogic]].
  */
object SubmissionReviewStartup {
  /** The page's container id. */
  val Root = "submissionReview"

  def isThisPage: Boolean = dom.document.getElementById(Root) != null

  def init(): Unit = {
    val fullInfo = HtmlFullWorkbookApp.fullInfo
    val logger = fullInfo.loggerSystemInfo.contentControlLogger
    HomepageStartupLogic.preheat()
    // The page serves the German course first; the flags switch languages.
    fullInfo.displayControl.changeHumanLanguage(AppLanguage.German)
    HomepageStartupLogic.renderElementIntoApp(logger, new SubmissionReviewPage(fullInfo).getDomElement())
    HomepageStartupLogic.startLanguages(logger)
  }
}
