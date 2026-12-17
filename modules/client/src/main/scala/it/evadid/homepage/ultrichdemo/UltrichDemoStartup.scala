package it.evadid.homepage.ultrichdemo

import com.raquo.laminar.api.L
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp
import it.evadid.homepage.ultrichdemo.ui.FeedbackDemoElement
import org.scalajs.dom
import scala.scalajs.js.timers.setTimeout
import scala.util.Try

/** Startup of the Python feedback demo (`homepage/ultrichdemo`), a stand-alone page beside the workbooks: it may use
  * workbook infrastructure (commands, the worker, editors), but nothing outside this package depends on it.
  */
object UltrichDemoStartup {
  /** The page's container id. */
  val Root = "feedbackDemoRoot"

  def isThisPage: Boolean = dom.document.getElementById(Root) != null

  def init(): Unit = {
    val root = dom.document.documentElement
    Try(dom.window.localStorage.getItem("fd-theme")).toOption
      .filter(value => value == "light" || value == "dark")
      .foreach(value => root.setAttribute("data-theme", value))
    Option(dom.document.getElementById("fdThemeToggle")).foreach(_.addEventListener("click", (_: dom.Event) => {
      val next = if root.getAttribute("data-theme") == "light" then "dark" else "light"
      dom.document.body.classList.add("fd-theme-switching")
      root.setAttribute("data-theme", next)
      Try(dom.window.localStorage.setItem("fd-theme", next))
      setTimeout(380) {
        dom.document.body.classList.remove("fd-theme-switching")
      }
    }))
    L.render(dom.document.getElementById(Root), FeedbackDemoElement.element(HtmlFullWorkbookApp.fullInfo))
  }
}
