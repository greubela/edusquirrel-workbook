package it.evadid.workbook.content

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.content.test.CreateEmbroideryPreviewWorkbook
import it.evadid.workbook.content.wip.{CreateBlockchainWorkbook, CreateCompressionWorkbook, CreateEvacuationWorkbook, CreateImageRecognitionWorkbook, CreatePhishingWorkbook, CreatePrimmPythonWorkbook}

/** Public digital offerings only. Developer demos and PDF-only workbooks are excluded.
  * Native entries also supply the factories of their workbook pages ([[SiteRoute.Workbook]], addressed by the entry's id).
  * [[tools]] are the editor pages the catalogue offers beside the workbooks.
  */
object DigitalWorkbookCatalog {
  case class NativeWorkbook(factory: () => WorkbookFactory)

  /** `target` is the card's link: an `https://` address, or a path relative to the site's root. */
  case class Entry(id: String, author: String, image: String, target: String,
      native: Option[NativeWorkbook] = None, inProgress: Boolean = false) {
    /** The entry's language-map keys are its ID in camelCase: `compression-lab` names `compressionLabTitle`. */
    private def keyStem: String = id.split('-').toList match {
      case first :: rest => (first :: rest.map(_.capitalize)).mkString;
      case Nil => id
    }

    def titleKey: String = s"workbookSelection/${keyStem}Title"

    def descriptionKey: String = s"workbookSelection/${keyStem}Description"

    def isExternal: Boolean = target.startsWith("https://")
  }

  private def workbook(id: String, author: String, image: String, factory: () => WorkbookFactory): Entry =
    Entry(id, author, image, SiteRoute.Workbook(id).href, Some(NativeWorkbook(factory)), inProgress = true)

  val entries: Seq[Entry] = List(
    workbook("evacuation", "André Greubel", "img/art/mockup/Evakuierung.jpg", CreateEvacuationWorkbook.apply),
    workbook("plant", "Yanneck Dimitrov", "img/art/mockup/pflanzengiessen.jpg", () => CreatePlantworkshopWorkbook()),
    workbook("blockchain", "Till Favier", "img/art/mockup/Bitcoin.png", CreateBlockchainWorkbook.apply),
    workbook("images", "Dominic Schattka", "img/art/mockup/Bilderkennung.png", CreateImageRecognitionWorkbook.apply),
    workbook("monks", "André Greubel", "img/art/mockup/monks-workbook.png", CreateMonksWorkbook.apply),
    workbook("embroidery", "André Greubel", "img/art/mockup/Stickmaschine.png", CreateEmbroideryWorkbook.apply),
    workbook("embroidery-preview", "André Greubel", "img/art/mockup/Stickmaschine.png", CreateEmbroideryPreviewWorkbook.apply),
    workbook("compression", "Yanneck Dimitrov", "img/art/mockup/compression-chatgpt.png", CreateCompressionWorkbook.apply),
    workbook("phishing", "Marvin Kretschmer", "img/art/mockup/Phishing.png", CreatePhishingWorkbook.apply),
    Entry("scratch", "Hoang Tang Griep", "https://tanghoang.github.io/arbeitsheft-digital-scratch/assets/moving_rohr-B41RzHuV.gif", "https://tanghoang.github.io/arbeitsheft-digital-scratch/chapter/einleitung"),
    Entry("caesar", "Maximilian Droste", "img/art/mockup/caesar-chatgpt.webp", "resources/programs/20260223MaxDrostePrimm/examples.htm"),
    Entry("qr", "Lucas Reisig", "https://evadid.it/LucasQR/qr_example.png", "https://evadid.it/LucasQR/"),
    workbook("primm-python", "Maximilian Droste", "workbookresources/primmPython/turtle-beispielgrafik.jpg", CreatePrimmPythonWorkbook.apply),
    Entry("python", "Maximilian Droste", "programs/20260223MaxDrostePrimm/img/turtle-beispielgrafik.jpg", "resources/programs/20260223MaxDrostePrimm/index.htm"),
    Entry("compression-lab", "Yanneck Dimitrov", "img/art/mockup/compression-chatgpt.png", "resources/programs/20260907Datenkompression/index.html")
  )

  /** Tools for teachers and authors and other pages beside the workbooks, shown in a section of their own after them. */
  val tools: Seq[Entry] = List(
    Entry("workbook-editor", "André Greubel", "img/art/mockup/workbook-editor.webp", SiteRoute.Editor(SiteEditor.Workbook).href),
    Entry("review", "André Greubel", "img/art/mockup/review.webp", SiteRoute.Tool(SiteTool.Review).href),
    Entry("shape-of-the-day", "André Greubel", "img/art/mockup/shape-of-the-day.png", SiteRoute.ShapeOfTheDay.href)
  )

  /** The native workbook of the entry `id`. */
  def nativeWorkbook(id: String): Option[NativeWorkbook] = entries.find(_.id == id).flatMap(_.native)

  /** The entry whose workbook is `workbookId`. */
  def entryOf(workbookId: WorkbookId): Option[Entry] =
    entries.find(_.native.exists(_.factory().workbookId == workbookId))

  /** The factory of the native workbook `workbookId`, which gives its current definition. */
  def factory(workbookId: WorkbookId): Option[WorkbookFactory] =
    entries.flatMap(_.native).map(_.factory()).find(_.workbookId == workbookId)
}
