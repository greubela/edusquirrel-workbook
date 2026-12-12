package it.evadid.homepage.control.startup

import it.evadid.workbook.session.AllWorkbookInfo
import com.raquo.laminar.api.L.*
import it.evadid.distribution.command.SerializedException
import it.evadid.facades.{Algebrite, CodeMirror, JSXGraph, Snap, Workers}
import it.evadid.homepage.control.change.LanguageMapStorageControl.STARTUP_STRATEGY.CONTINUE_IMMEDIATELY
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp
import it.evadid.homepage.webElements.review.SubmissionReviewPage
import it.evadid.homepage.workbook.content.DigitalWorkbookCatalog
import it.evadid.homepage.workbook.content.test.CreateTestWorkbook
import it.evadid.util.logging.Logger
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
    val turtlePages = List("workbookTest", "workbookEmbroidery", "workbookEmbroideryPreview", "workbookMonks", SubmissionReviewRoot)
    if turtlePages.exists(id => dom.document.getElementById(id) != null) then {
      Snap.preload().failed.foreach(_ => ())
      JSXGraph.preload().failed.foreach(_ => ())
    }
  }

  /** The container of the grading page (`homepage/submissionReview`). */
  val SubmissionReviewRoot = "submissionReview"

  private val tryToLoad: Seq[String] =
    Seq("landingPage", "loginPage", "plantWorkshopApp", "workbookTest") ++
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
    fullInfo.contentControl.languageStorage.ensureStartup(CONTINUE_IMMEDIATELY).failed.foreach { err =>
      logger.logExceptionWarn("Language startup unavailable", err)
    }
    fullInfo.userSessionControl.tryAutoLogin().failed.foreach { err =>
      logger.logWarn(s"auto login was not possible: ${err.getMessage}")
    }
  }

  /** The grading page: reviews submitted session files of workbooks with a review scheme, outside any workbook. */
  def initSubmissionReview(): Unit = {
    val fullInfo = HtmlFullWorkbookApp.fullInfo
    val logger = fullInfo.loggerSystemInfo.contentControlLogger
    preheat()
    // The page serves the German course first; the flags switch languages.
    fullInfo.displayControl.changeHumanLanguage(it.evadid.core.datastructures.language.AppLanguage.German)
    val container = dom.document.getElementById(SubmissionReviewRoot)
    container.textContent = ""
    render(container, new SubmissionReviewPage(fullInfo).getDomElement())
    fullInfo.contentControl.languageStorage.ensureStartup(CONTINUE_IMMEDIATELY).failed.foreach { err =>
      logger.logExceptionWarn("Language startup unavailable", err)
    }
  }

  def loadWorkbookById(workbookId: String): Option[AllWorkbookInfo] =
    if (workbookId == "workbookTest") Some(CreateTestWorkbook(HtmlFullWorkbookApp.fullInfo).createEverything)
    else DigitalWorkbookCatalog.nativeWorkbook(workbookId)
      .map(_.factory(HtmlFullWorkbookApp.fullInfo).createEverything)

}
