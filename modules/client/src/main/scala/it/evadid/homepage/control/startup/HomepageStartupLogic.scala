package it.evadid.homepage.control.startup

import it.evadid.workbook.session.AllWorkbookInfo
import com.raquo.laminar.api.L.*
import it.evadid.core.util.error.SerializedException
import it.evadid.facades.{Algebrite, CodeMirror, JSXGraph, Snap, Workers}
import it.evadid.homepage.control.change.LanguageMapStorageControl.STARTUP_STRATEGY.CONTINUE_IMMEDIATELY
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp
import it.evadid.workbook.content.DigitalWorkbookCatalog
import it.evadid.workbook.content.test.CreateTestWorkbook
import it.evadid.core.util.logging.Logger
import org.scalajs.dom

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue


object HomepageStartupLogic {
  private val preheatingStarted = Var(false)

  def preheat(): Unit = if !preheatingStarted.now() then {
    preheatingStarted.set(true)
    // Start requests immediately; never await them from the render path.
    CodeMirror.preload().failed.foreach(_ => ())
    Algebrite.preload().failed.foreach(_ => ())
    ClientRuntimeConfig.load().foreach { config =>
      val count = config.get("EDUSQUIRREL_BACKEND_MODULE_WORKERS").flatMap(_.toIntOption).filter(_ >= 0).getOrElse(1)
      Workers.preheat(count, ClientRuntimeConfig.workerUrl)
    }
    val turtlePages = List("workbookTest", "workbookEmbroidery", "workbookEmbroideryPreview", "workbookMonks", SubmissionReviewStartup.Root,
      EvaEditorPageStartup.Root, WorkbookEditorStartup.Root)
    if turtlePages.exists(id => dom.document.getElementById(id) != null) then {
      Snap.preload().failed.foreach(_ => ())
      JSXGraph.preload().failed.foreach(_ => ())
    }
  }

  private val tryToLoad: Seq[String] =
    Seq("landingPage", "loginPage", "workbookTest", SubmissionReviewStartup.Root, EvaEditorPageStartup.Root, WorkbookEditorStartup.Root) ++
      DigitalWorkbookCatalog.entries.flatMap(_.native.map(_.containerId))

  /** Known container ids present on the current page. */
  private def canLoad: Seq[String] = tryToLoad.filter(id => dom.document.getElementById(id) != null)

  def renderElementIntoApp(logger: Logger, domElement: Element): Unit = {
    val containerIds = canLoad
    if (containerIds.isEmpty) {
      logger.logException(SerializedException("Cannot load content, because there is no known container id to render it into :-("))
      dom.document.body.appendChild(div(s"Content cannot be loaded, look at the console to find out more :-(").ref)
    } else {
      val container = dom.document.getElementById(containerIds.head)
      container.textContent = ""
      if (dom.document.readyState == "loading") renderOnDomContentLoaded(container, domElement)
      else render(container, domElement)
    }
  }

  def initHomepage(): Unit = {
    val fullInfo = HtmlFullWorkbookApp.fullInfo
    val logger = fullInfo.loggerSystemInfo.contentControlLogger

    preheat()
    val workbook: Option[AllWorkbookInfo] = canLoad.headOption.flatMap(loadWorkbookById)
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

  def loadWorkbookById(workbookId: String): Option[AllWorkbookInfo] =
    if (workbookId == "workbookTest") Some(CreateTestWorkbook().createEverything)
    else DigitalWorkbookCatalog.nativeWorkbook(workbookId)
      .map(_.factory().createEverything)

}
