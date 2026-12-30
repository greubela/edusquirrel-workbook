package it.evadid.workbook.content

import it.evadid.workbook.content.test.CreateTestWorkbook

/** A page of the client and its address: the one place that turns a path below `homepage/` into a page and a page into
  * its path. Every such page is the one document `homepage/app.html`, which the servers deliver for paths without a file
  * (`deployment/client/homepage.htaccess`, `tools/dev/site-files.mjs`, GitHub Pages' `404.html`); the client reads the
  * route from its address and starts the page.
  *
  * Addresses: `workbook/` (the catalogue), `workbook/<catalogue id>/` (a workbook, [[DigitalWorkbookCatalog]], and the
  * developer's design workbook `workbook/design/`), `editor/<editor>/`, `tool/<tool>/` and `shapeOfTheDay/`
  * ([[ShapeOfTheDay]]).
  */
enum SiteRoute {
  case Catalogue
  case Workbook(id: String)
  case Editor(editor: SiteEditor)
  case Tool(tool: SiteTool)
  case ShapeOfTheDay

  /** The path below `homepage/`, ending in `/`. */
  def path: String = this match {
    case Catalogue => s"${SiteRoute.WorkbookSection}/"
    case Workbook(id) => s"${SiteRoute.WorkbookSection}/$id/"
    case Editor(editor) => s"${SiteRoute.EditorSection}/${editor.name}/"
    case Tool(tool) => s"${SiteRoute.ToolSection}/${tool.name}/"
    case ShapeOfTheDay => s"${SiteRoute.ShapeOfTheDaySection}/"
  }

  /** The address relative to the site's root (the folder holding `homepage/`). */
  def href: String = SiteRoute.Folder + path
}

/** The pages that show one editor on its own. */
enum SiteEditor(val name: String) {
  case Eva extends SiteEditor("eva")
  case EvacuationGrid extends SiteEditor("evacuation-grid")
  case EvacuationFlow extends SiteEditor("evacuation-flow")
  case Workbook extends SiteEditor("workbook")
}

/** What a simulator's page ([[SiteEditor.EvacuationGrid]], [[SiteEditor.EvacuationFlow]]) shows of its one free
  * answer, named by its query's `mode` parameter: building it or simulating it. Without a mode the page shows the whole
  * simulator; a mode is only a view, so what is built in one is simulated in the other. An exercise decides itself what
  * its page shows, so the parameter applies only to the free answer.
  */
enum SimulatorMode(val name: String) {
  case Build extends SimulatorMode("build")
  case Simulate extends SimulatorMode("simulate")
}

object SimulatorMode {
  val Parameter = "mode"

  /** The mode the page's query names (`parameter` reads one of its parameters): none, the whole simulator, for no or an
    * unknown value.
    */
  def fromQuery(parameter: String => Option[String]): Option[SimulatorMode] =
    parameter(Parameter).map(_.trim).flatMap(name => values.find(_.name == name))

  /** Whether the part of a simulator that serves `part` shows in `mode`. */
  def shows(mode: Option[SimulatorMode], part: SimulatorMode): Boolean = mode.forall(_ == part)
}

/** The pages that are tools beside the workbooks. */
enum SiteTool(val name: String) {
  case Review extends SiteTool("review")
  case FeedbackDemo extends SiteTool("feedback-demo")
}

object SiteRoute {
  /** The folder of the client's pages, relative to the site's root. */
  val Folder = "homepage/"

  private val WorkbookSection = "workbook"
  private val EditorSection = "editor"
  private val ToolSection = "tool"
  private val ShapeOfTheDaySection = "shapeOfTheDay"

  /** The workbook for developers, which the catalogue does not list. */
  val DesignWorkbook = "design"

  /** The static start page, relative to `homepage/`, which addresses that name no page lead to. */
  val StartPage = "index.html"

  /** The factory of the workbook page `id`. */
  def workbookFactory(id: String): Option[WorkbookFactory] =
    if id == DesignWorkbook then Some(CreateTestWorkbook())
    else DigitalWorkbookCatalog.nativeWorkbook(id).map(_.factory())

  /** The page at `path` (below `homepage/`, with or without its final `/`, without query and fragment). */
  def parse(path: String): Option[SiteRoute] = path.stripSuffix("/").split('/').toList match {
    case List(WorkbookSection) => Some(Catalogue)
    case List(WorkbookSection, id) => Option.when(workbookFactory(id).nonEmpty)(Workbook(id))
    case List(EditorSection, name) => SiteEditor.values.find(_.name == name).map(Editor(_))
    case List(ToolSection, name) => SiteTool.values.find(_.name == name).map(Tool(_))
    case List(ShapeOfTheDaySection) => Some(ShapeOfTheDay)
    case _ => None
  }

  /** The folders below `homepage/` that each held a page of their own before there were routes. Links to them are printed
    * in workbooks and sent to schools, so they still lead to their page.
    */
  val formerFolders: Map[String, SiteRoute] = Map(
    "workbooks" -> Catalogue,
    "workbookDesign" -> Workbook(DesignWorkbook),
    "evacuationWorkbook" -> Workbook("evacuation"),
    "plantWorkshopWorkbook" -> Workbook("plant"),
    "blockchainWorkbook" -> Workbook("blockchain"),
    "imageRecognitionWorkbook" -> Workbook("images"),
    "monksWorkbook" -> Workbook("monks"),
    "embroideryWorkbook" -> Workbook("embroidery"),
    "embroideryPreviewWorkbook" -> Workbook("embroidery-preview"),
    "compressionWorkbook" -> Workbook("compression"),
    "phishingWorkbook" -> Workbook("phishing"),
    "primmPythonWorkbook" -> Workbook("primm-python"),
    "evaEditor" -> Editor(SiteEditor.Eva),
    "workbookEditor" -> Editor(SiteEditor.Workbook),
    "submissionReview" -> Tool(SiteTool.Review),
    "ultrichdemo" -> Tool(SiteTool.FeedbackDemo))

  /** What the client does for `path` (below `homepage/`): start its page (`Right`), or go to another address relative to
    * `homepage/` (`Left`), the page a former folder now has or else the start page.
    */
  def resolve(path: String): Either[String, SiteRoute] =
    parse(path).toRight(formerFolders.get(path.stripSuffix("/")).fold(StartPage)(_.path))
}
