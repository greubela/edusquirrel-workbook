package it.evadid.homepage.control.startup

import it.evadid.workbook.session.AllWorkbookInfo
import com.raquo.laminar.api.L.*
import it.evadid.core.util.error.SerializedException
import it.evadid.facades.{Algebrite, CodeMirror, JSXGraph, Snap, Workers}
import it.evadid.homepage.control.change.LanguageMapStorageControl.STARTUP_STRATEGY.CONTINUE_IMMEDIATELY
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp
import it.evadid.core.util.logging.Logger
import org.scalajs.dom

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue


/** What every page shares: preheating, mounting into `#app` and language startup ([[SitePages]] chooses the page). */
object HomepageStartupLogic {
  private val preheatingStarted = Var(false)

  /** Starts loading what pages need early, once; `turtle` pages also preload Snap and JSXGraph. */
  def preheat(turtle: Boolean): Unit = if !preheatingStarted.now() then {
    preheatingStarted.set(true)
    // Start requests immediately; never await them from the render path.
    CodeMirror.preload().failed.foreach(_ => ())
    Algebrite.preload().failed.foreach(_ => ())
    ClientRuntimeConfig.load().foreach { config =>
      val count = config.get("EDUSQUIRREL_BACKEND_MODULE_WORKERS").flatMap(_.toIntOption).filter(_ >= 0).getOrElse(1)
      Workers.preheat(count, ClientRuntimeConfig.workerUrl)
    }
    if turtle then {
      Snap.preload().failed.foreach(_ => ())
      JSXGraph.preload().failed.foreach(_ => ())
    }
  }

  /** The element `homepage/app.html` holds for the page. */
  val AppRoot = "app"

  def renderElementIntoApp(logger: Logger, domElement: Element): Unit =
    Option(dom.document.getElementById(AppRoot)) match {
      case None =>
        logger.logException(SerializedException(s"Cannot load content: the page has no #$AppRoot element"))
      case Some(container) =>
        container.textContent = ""
        render(container, domElement)
    }

  /** A workbook page, or the catalogue without `workbook`. */
  def initHomepage(workbook: Option[AllWorkbookInfo]): Unit = {
    val fullInfo = HtmlFullWorkbookApp.fullInfo
    val logger = fullInfo.loggerSystemInfo.contentControlLogger
    // Opening the workbook also selects its default languages.
    fullInfo.workbookNavigationControl.changeWorkbook(workbook)

    // Mount first. Cache restoration and remote language refresh update its signals later.
    renderElementIntoApp(logger, HtmlFullWorkbookApp.getDomElement())
    startLanguages(logger)
    fullInfo.userSessionControl.tryAutoLogin().failed.foreach { err =>
      logger.logWarn(s"auto login was not possible: ${err.getMessage}")
    }
  }

  /** Restores the cached language maps and refreshes them remotely; a mounted page's signals follow. */
  def startLanguages(logger: Logger): Unit =
    HtmlFullWorkbookApp.fullInfo.contentControl.languageStorage.ensureStartup(CONTINUE_IMMEDIATELY).failed.foreach { err =>
      logger.logExceptionWarn("Language startup unavailable", err)
    }
}
