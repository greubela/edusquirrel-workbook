package it.evadid.workbook.content

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.WorkbookContentLabel

/** A page of the client and its address: the one place that turns a path below `homepage/` into a page and a page into
  * its path. Every such page is the one document `homepage/app.html`, which the servers deliver for paths without a file
  * (`deployment/client/homepage.htaccess`, `tools/dev/site-files.mjs`, GitHub Pages' `404.html`); the client reads the
  * route from its address and starts the page.
  *
  * Addresses: `workbook/` (the catalogue), `workbook/<page id>/` (a workbook, [[WorkbookRegister]]),
  * `editor/<editor>/`, `tool/<tool>/` and `shapeOfTheDay/` ([[ShapeOfTheDay]]).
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

  /** The page's own title, which its header or bar, the user menu's navigation and its catalogue card show; none for a
    * page titled by its workbook or by itself.
    */
  def title: Option[LanguageMapContentId] = this match {
    case Catalogue => Some(SiteRoute.CatalogueTitle)
    case ShapeOfTheDay => Some(_root_.it.evadid.workbook.content.ShapeOfTheDay.title)
    case Editor(editor) => Some(editor.title)
    case Workbook(_) | Tool(_) => None
  }
}

/** The pages that show one editor on its own, each with its title. */
enum SiteEditor(val name: String, val title: LanguageMapContentId) {
  case Eva extends SiteEditor("eva", WorkbookContentLabel.SitePage("evaTitle"))
  case EvacuationGrid extends SiteEditor("evacuation-grid", WorkbookContentLabel.SitePage("evacuationGridTitle"))
  case EvacuationFlow extends SiteEditor("evacuation-flow", WorkbookContentLabel.SitePage("evacuationFlowTitle"))
  case NetworkTrainer extends SiteEditor("network-trainer", WorkbookContentLabel.SitePage("networkTrainerTitle"))
  case ClusterLab extends SiteEditor("cluster-lab", WorkbookContentLabel.SitePage("clusterLabTitle"))
  case Workbook extends SiteEditor("workbook", WorkbookContentLabel.WorkbookEditor("Title"))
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
  /** The mode the page's query names: none, the whole simulator, for no or an unknown value. */
  def fromQuery(parameter: String => Option[String]): Option[SimulatorMode] = ModeParameter.fromQuery(values.toSeq, _.name, parameter)
}

/** What the cluster lab's page ([[SiteEditor.ClusterLab]]) shows, named by its query's `mode` parameter: changing the
  * data set, running the algorithm on it, or analysing its result. Without a mode the page shows all three.
  */
enum ClusterLabMode(val name: String) {
  case Data extends ClusterLabMode("data")
  case Cluster extends ClusterLabMode("cluster")
  case Analyze extends ClusterLabMode("analyze")
}

object ClusterLabMode {
  /** The mode the page's query names: none, the whole cluster lab, for no or an unknown value. */
  def fromQuery(parameter: String => Option[String]): Option[ClusterLabMode] = ModeParameter.fromQuery(values.toSeq, _.name, parameter)
}

/** The one query parameter `mode` of an editor's page that shows only one of the editor's modes. */
object ModeParameter {
  private val Name = "mode"

  /** The mode among `modes` that the page's query names (`parameter` reads one of its parameters); none for no or an
    * unknown value.
    */
  def fromQuery[M](modes: Seq[M], name: M => String, parameter: String => Option[String]): Option[M] =
    parameter(Name).map(_.trim).flatMap(value => modes.find(name(_) == value))
}

/** The pages that are tools beside the workbooks. */
enum SiteTool(val name: String) {
  case Review extends SiteTool("review")
  case FeedbackDemo extends SiteTool("feedback-demo")
  case ClassOverview extends SiteTool("class-overview")
}

object SiteRoute {
  /** The folder of the client's pages, relative to the site's root. */
  val Folder = "homepage/"

  private val WorkbookSection = "workbook"
  private val EditorSection = "editor"
  private val ToolSection = "tool"
  private val ShapeOfTheDaySection = "shapeOfTheDay"

  /** The page at `path` (below `homepage/`, with or without its final `/`, without query and fragment). */
  def parse(path: String): Option[SiteRoute] = path.stripSuffix("/").split('/').toList match {
    case List(WorkbookSection) => Some(Catalogue)
    case List(WorkbookSection, id) => Option.when(WorkbookRegister.named(id).nonEmpty)(Workbook(id))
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
    "workbookDesign" -> Workbook(WorkbookRegister.Design),
    "evacuationWorkbook" -> Workbook("evacuation"),
    "plantWorkshopWorkbook" -> Workbook("plant"),
    "blockchainWorkbook" -> Workbook("blockchain"),
    "imageRecognitionWorkbook" -> Workbook("images"),
    "monksWorkbook" -> Workbook("monks"),
    "embroideryWorkbook" -> Workbook("embroidery"),
    "embroideryPreviewWorkbook" -> Workbook("embroidery"),
    "compressionWorkbook" -> Workbook("compression"),
    "phishingWorkbook" -> Workbook("phishing"),
    "primmPythonWorkbook" -> Workbook("primm-python"),
    "evaEditor" -> Editor(SiteEditor.Eva),
    "workbookEditor" -> Editor(SiteEditor.Workbook),
    "submissionReview" -> Tool(SiteTool.Review),
    "ultrichdemo" -> Tool(SiteTool.FeedbackDemo))

  /** The catalogue's title. */
  val CatalogueTitle: LanguageMapContentId = LanguageMapContentId("workbookSelection", "title")

  /** The pages the user menu's navigation leads to, in this order, each named by its [[SiteRoute.title]] (so each has
    * one). The class
    * overview needs a workbook, so the menu adds it beside these where a workbook is shown ([[ClassOverviewAddress]]).
    */
  val navigation: Seq[SiteRoute] = Seq(Catalogue, ShapeOfTheDay, Editor(SiteEditor.Eva), Editor(SiteEditor.Workbook))

  /** What the client does for `path` (below `homepage/`): start its page (`Right`), or go to another address relative to
    * `homepage/` (`Left`), the page a former folder now has or else the catalogue.
    */
  def resolve(path: String): Either[String, SiteRoute] =
    parse(path).toRight(formerFolders.get(path.stripSuffix("/")).fold(Catalogue.path)(_.path))
}
