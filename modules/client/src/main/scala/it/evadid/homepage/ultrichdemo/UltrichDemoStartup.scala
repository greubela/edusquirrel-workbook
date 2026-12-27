package it.evadid.homepage.ultrichdemo

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp
import it.evadid.homepage.control.startup.{HomepageStartupLogic, SitePages}
import it.evadid.homepage.ultrichdemo.ui.FeedbackDemoElement
import it.evadid.workbook.content.SiteRoute
import org.scalajs.dom

import scala.scalajs.js.timers.setTimeout
import scala.util.Try

/** Startup of the Python feedback demo (`homepage/tool/feedback-demo`), a stand-alone page beside the workbooks: it may
  * use workbook infrastructure (commands, the worker, editors), but nothing outside this package depends on it. It is
  * dark unless the visitor chose light before.
  */
object UltrichDemoStartup {
  def init(): Unit = {
    val root = dom.document.documentElement
    root.setAttribute("data-theme", Try(dom.window.localStorage.getItem("fd-theme")).toOption
      .filter(value => value == "light" || value == "dark").getOrElse("dark"))

    def toggleTheme(): Unit = {
      val next = if root.getAttribute("data-theme") == "light" then "dark" else "light"
      dom.document.body.classList.add("fd-theme-switching")
      root.setAttribute("data-theme", next)
      Try(dom.window.localStorage.setItem("fd-theme", next))
      setTimeout(380) {
        dom.document.body.classList.remove("fd-theme-switching")
      }
    }

    val fullInfo = HtmlFullWorkbookApp.fullInfo
    val logger = fullInfo.loggerSystemInfo.contentControlLogger
    HomepageStartupLogic.renderElementIntoApp(logger, div(
      // FeedbackDemoElement names the back link in the chosen language.
      a(idAttr := "fdBackBtn", href := SitePages.url(SiteRoute.Folder), "← Zurück"),
      button(cls := "fd-theme-toggle", aria.label := "Thema wechseln", onClick --> (_ => toggleTheme()),
        span(cls := "fd-tt-track", span(cls := "fd-tt-thumb"),
          span(cls := "fd-tt-icon fd-tt-icon--dark", aria.hidden := true), span(cls := "fd-tt-icon fd-tt-icon--light", aria.hidden := true))),
      FeedbackDemoElement.element(fullInfo)))
    // The rule hints are texts of the language maps.
    HomepageStartupLogic.startLanguages(logger)
  }
}
