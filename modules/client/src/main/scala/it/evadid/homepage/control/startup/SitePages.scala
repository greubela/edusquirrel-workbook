package it.evadid.homepage.control.startup

import com.raquo.laminar.api.L.*
import it.evadid.core.util.browser.FetchFromRemote
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp
import it.evadid.homepage.ultrichdemo.UltrichDemoStartup
import it.evadid.homepage.webElements.workbookEditor.WorkbookEditorPage
import it.evadid.homepage.webElements.sitePage.{ClusterLabPage, EvaEditorPage, EvacuationFlowPage, EvacuationGridPage, NetworkTrainerPage}
import it.evadid.workbook.content.{ClusterLabMode, CreateEvaEditorWorkbook, CreateEvacuationEditorWorkbook, CreateNetworkTrainerWorkbook, SimulatorMode, SiteEditor, SiteRoute, SiteTool, WorkbookRegister}
import org.scalajs.dom

import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue


/** Starts the page the address names ([[SiteRoute]]) in `homepage/app.html`: what each page needs besides its content
  * (its stylesheets, a class on `body`, its tab title, whether it preloads Snap and JSXGraph) and its startup. An address
  * that names no page goes on to the page a former folder now has, or to the catalogue.
  */
object SitePages {
  /** The stylesheets every workbook page and editor uses, relative to the site's root. */
  private val Workbook = "homepage/css/workbook/workbook.css"
  private val JsxGraph = "resources/programs/20261004JSXGraph/jsxgraph.css"

  /** What a page needs besides its content; `title` is the tab's title (workbook pages show their workbook's). A page that
    * only goes on to another one does not `preload` editors and workers.
    */
  private final case class Page(stylesheets: Seq[String], title: Option[String] = None, bodyClass: Option[String] = None,
      turtle: Boolean = false, preload: Boolean = true)

  private def page(route: SiteRoute): Page = route match {
    case SiteRoute.Catalogue => Page(Seq(Workbook), title = Some("Digital workbooks · EduSquirrel"))
    case SiteRoute.Workbook(id) =>
      val turtle = WorkbookRegister.named(id).exists(_.preloadsTurtle)
      Page(Seq(Workbook) ++ Option.when(turtle)(JsxGraph), turtle = turtle)
    case SiteRoute.Editor(SiteEditor.Eva | SiteEditor.EvacuationGrid | SiteEditor.EvacuationFlow | SiteEditor.NetworkTrainer | SiteEditor.ClusterLab) =>
      Page(Seq(Workbook, "homepage/css/site-page.css", JsxGraph), bodyClass = Some("site-page-body"), turtle = true)
    case SiteRoute.Editor(SiteEditor.Workbook) =>
      Page(Seq(Workbook, "homepage/css/site-page.css", "homepage/css/workbook-editor.css", JsxGraph), bodyClass = Some("site-page-body"),
        title = Some("Workbook-Editor · EduSquirrel"), turtle = true)
    case SiteRoute.Tool(SiteTool.Review) =>
      Page(Seq(Workbook, "homepage/css/site-page.css", "homepage/css/submission-review.css"), title = Some("Korrekturmodus · EduSquirrel"),
        bodyClass = Some("site-page-body"), turtle = true)
    case SiteRoute.Tool(SiteTool.ClassOverview) =>
      Page(Seq(Workbook, "homepage/css/site-page.css", JsxGraph), title = Some("Klassenübersicht · EduSquirrel"),
        bodyClass = Some("site-page-body"), turtle = true)
    case SiteRoute.Tool(SiteTool.FeedbackDemo) =>
      Page(Seq("homepage/css/ultrichdemo.css", "homepage/css/structure-editor.css"), title = Some("Feedback Demo"))
    case SiteRoute.ShapeOfTheDay => Page(Nil, preload = false)
  }

  /** The full address of `href`, a path relative to the site's root (such as [[SiteRoute.href]]); an absolute address stays
    * as it is. */
  def url(href: String): String = new dom.URL(href, FetchFromRemote.siteRoot).href

  /** The current address's path below `homepage/`. */
  private def currentPath: String = {
    val folder = new dom.URL(url(SiteRoute.Folder)).pathname
    val path = dom.window.location.pathname
    if path.startsWith(folder) then path.substring(folder.length) else ""
  }

  def start(): Unit = SiteRoute.resolve(currentPath) match {
    case Left(target) =>
      val location = dom.window.location
      location.replace(url(SiteRoute.Folder + target) + location.search + location.hash)
    case Right(route) =>
      val shown = page(route)
      if shown.preload then HomepageStartupLogic.preheat(shown.turtle)
      shown.bodyClass.foreach(dom.document.body.classList.add)
      showTitle(shown.title)
      // The page starts once its stylesheets are there, so that what it draws at once reads their colours (CssColors).
      Future.sequence(shown.stylesheets.map(stylesheet)).foreach(_ => launch(route))
  }

  private def launch(route: SiteRoute): Unit = route match {
    case SiteRoute.Catalogue => HomepageStartupLogic.initHomepage(None)
    case SiteRoute.Workbook(id) => HomepageStartupLogic.initHomepage(WorkbookRegister.named(id).map(_.createEverything))
    case SiteRoute.Editor(SiteEditor.Eva) =>
      EditorPageStartup.start(SiteEditor.Eva, CreateEvaEditorWorkbook.createEverything, EvaEditorPage(_, _))
    case SiteRoute.Editor(SiteEditor.EvacuationGrid) => EditorPageStartup.start(SiteEditor.EvacuationGrid,
      CreateEvacuationEditorWorkbook.createEverything, EvacuationGridPage(_, _, SimulatorMode.fromQuery(EditorPageStartup.parameter)))
    case SiteRoute.Editor(SiteEditor.EvacuationFlow) => EditorPageStartup.start(SiteEditor.EvacuationFlow,
      CreateEvacuationEditorWorkbook.createEverything, EvacuationFlowPage(_, _, SimulatorMode.fromQuery(EditorPageStartup.parameter)))
    case SiteRoute.Editor(SiteEditor.NetworkTrainer) =>
      EditorPageStartup.start(SiteEditor.NetworkTrainer, CreateNetworkTrainerWorkbook.createEverything, NetworkTrainerPage(_, _))
    case SiteRoute.Editor(SiteEditor.ClusterLab) => EditorPageStartup.withoutAnswers(
      ClusterLabPage(_, ClusterLabMode.fromQuery(EditorPageStartup.parameter)))
    case SiteRoute.Editor(SiteEditor.Workbook) => EditorPageStartup.withoutAnswers(new WorkbookEditorPage(_).getDomElement())
    case SiteRoute.Tool(SiteTool.Review) => SubmissionReviewStartup.init()
    case SiteRoute.Tool(SiteTool.FeedbackDemo) => UltrichDemoStartup.init()
    case SiteRoute.Tool(SiteTool.ClassOverview) => ClassOverviewStartup.init()
    case SiteRoute.ShapeOfTheDay => ShapeOfTheDayStartup.init()
  }

  /** The tab shows `title`, or else the open workbook's title. */
  private def showTitle(title: Option[String]): Unit = {
    val signals = HtmlFullWorkbookApp.fullInfo.signals
    val shown: Signal[String] = title.fold(signals.workbook.flatMapSwitch {
      case Some(info) => signals.textSignal(info.loadedWorkbook.metadata.workbookTitle)
      case None => Val("EduSquirrel")
    })(Val(_))
    shown.foreach(dom.document.title = _)(using unsafeWindowOwner)
  }

  /** Adds the stylesheet `href` (relative to the site's root) to the page; completes once it is loaded or failed. It
    * blocks rendering until then, as a stylesheet of the document's own head does, so that the page never shows unstyled
    * (where browsers know `blocking="render"`).
    */
  private def stylesheet(href: String): Future[Unit] = {
    val link = dom.document.createElement("link").asInstanceOf[dom.html.Link]
    val loaded = Promise[Unit]()
    // A stylesheet that fails to load leaves the page unstyled but still starts it.
    link.addEventListener("load", (_: dom.Event) => loaded.trySuccess(()))
    link.addEventListener("error", (_: dom.Event) => loaded.trySuccess(()))
    link.rel = "stylesheet"
    link.setAttribute("blocking", "render")
    link.href = url(href)
    dom.document.head.appendChild(link)
    loaded.future
  }
}
