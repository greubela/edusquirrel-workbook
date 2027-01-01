package it.evadid.workbook.content

import it.evadid.workbook.content.wip.{CreateAutonomousWeaponsWorkbook, CreateBlockchainWorkbook, CreateCompressionWorkbook, CreateEvacuationWorkbook, CreateFaceRecognitionWorkbook, CreateImageRecognitionWorkbook, CreateJppWorkbook, CreatePhishingWorkbook, CreatePrimmPythonWorkbook, CreateRobotWorkbook, PrimmEdition, CreateTrackingWorkbook}

import it.evadid.core.datastructures.language.LanguageMapContentId

import java.time.LocalDate

/** Everything the start page (the catalogue, [[SiteRoute.Catalogue]]) offers, each entry as a card in its [[Section]].
  * Native entries also supply their workbook pages ([[SiteRoute.Workbook]], addressed by the entry's id), which
  * [[WorkbookRegister]] looks up.
  *
  * An entry holds four separate things: who and what it is (id, author, image, title and description), what it is
  * about ([[Topic]]), its [[EntryKind]] and its [[Maturity]] (its status; together they give its section), plus where its
  * card leads ([[Target]]).
  */
object DigitalWorkbookCatalog {
  /** What an entry is; [[Native]] carries the factory of its workbook, built only when its page opens. */
  enum EntryKind {
    case Native(factory: () => WorkbookFactory)
    case Standalone
    case Download
    /** An editor or tool to work with on its own, without a workbook. */
    case Tool
    /** A demo, a daily exercise or anything else of this site's own that is neither a workbook nor a tool. */
    case Demo
    case Offer
  }

  /** A section of the catalogue, in this order. Finished digital workbooks come first, then the printable ones, then the
    * digital workbooks still being migrated, so that what is ready is apart from what is not; then editors and tools, this
    * site's demos and the offers of others; unfinished material last.
    */
  enum Section(stem: String) {
    case ReadyWorkbooks extends Section("readyWorkbooks")
    case Downloads extends Section("download")
    case MigratingWorkbooks extends Section("migratingWorkbooks")
    case Tools extends Section("tools")
    case Demos extends Section("demos")
    case Offers extends Section("offers")
    case UnfinishedMaterial extends Section("unfinishedMaterial")

    def titleKey: String = s"workbookSelection/${stem}Title"

    def descriptionKey: String = s"workbookSelection/${stem}Description"
  }

  /** How finished an entry is; it places a digital workbook among the finished or the migrating ones, places unfinished
    * material apart, and orders the cards of a section: new, ready, unstable, unfinished.
    */
  enum Maturity {
    case Ready(since: LocalDate)
    /** Complete, but its content is still being reviewed or it is technically new. */
    case Unstable
    /** Tasks are missing or replaced by simpler ones. */
    case Unfinished
  }

  /** How long a ready entry counts as new. */
  val NewForDays: Int = 28

  /** The status a card shows: its [[Maturity]], with ready entries split into new and older ones. */
  enum Status {
    case New(since: LocalDate)
    case Ready
    case Unstable
    case Unfinished
  }

  /** The age group or reader an entry addresses. */
  enum Audience(val key: String) {
    case Primary extends Audience("primary")
    case LowerSecondary extends Audience("lowerSecondary")
    case UpperSecondary extends Audience("upperSecondary")
    case University extends Audience("university")
    case Teachers extends Audience("teachers")

    def labelKey: String = s"workbookSelection/audience${key.capitalize}"
  }

  /** What an entry teaches; each tag has one language-map key, shared by every entry that carries it. */
  enum Tag(val key: String) {
    case Programming extends Tag("programming")
    case Turtle extends Tag("turtle")
    case Python extends Tag("python")
    case Java extends Tag("java")
    case Scratch extends Tag("scratch")
    case Recursion extends Tag("recursion")
    case Ai extends Tag("ai")
    case Society extends Tag("society")
    case Security extends Tag("security")
    case Privacy extends Tag("privacy")
    case Cryptography extends Tag("cryptography")
    case Blockchain extends Tag("blockchain")
    case Encoding extends Tag("encoding")
    case Compression extends Tag("compression")
    case Simulation extends Tag("simulation")
    case PhysicalComputing extends Tag("physicalComputing")
    case Unplugged extends Tag("unplugged")
    case Mathematics extends Tag("mathematics")

    def labelKey: String = s"workbookSelection/tag${key.capitalize}"
  }

  /** What an entry is about: whom it addresses and what it teaches. */
  case class Topic(audience: Seq[Audience], tags: Seq[Tag])

  /** Where a card leads: a page of the client, a file below the site's root, or another site. */
  enum Target {
    case Page(route: SiteRoute)
    case File(path: String)
    case Web(url: String)

    /** The address relative to the site's root, or the other site's address. */
    def href: String = this match {
      case Page(route) => route.href
      case File(path) => path
      case Web(url) => url
    }
  }

  /** What a card says about how it opens, beside its status: in a new tab, or as a file to download in a format. */
  enum Opening {
    case External
    case Download(format: String)
  }

  /** `image` is a path relative to `resources/`: every preview image lies in the repository. */
  case class Entry(id: String, author: String, image: String, target: Target, kind: EntryKind, maturity: Maturity,
      about: Topic) {
    /** The entry's language-map keys are its ID in camelCase: `qr` names `qrTitle` and `qrDescription`. */
    private def keyStem: String = id.split('-').toList match {
      case first :: rest => (first :: rest.map(_.capitalize)).mkString
      case Nil => id
    }

    /** The title of the page the card leads to where that page has one ([[SiteRoute.title]]), else the entry's own. */
    def title: LanguageMapContentId = (target match {
      case Target.Page(route) => route.title
      case Target.File(_) | Target.Web(_) => None
    }).getOrElse(LanguageMapContentId("workbookSelection", s"${keyStem}Title"))

    def description: LanguageMapContentId = LanguageMapContentId("workbookSelection", s"${keyStem}Description")

    /** The factory of the entry's own workbook page, for a native entry. */
    def native: Option[() => WorkbookFactory] = kind match {
      case EntryKind.Native(factory) => Some(factory)
      case _ => None
    }

    def status(today: LocalDate): Status = maturity match {
      case Maturity.Ready(since) => if since.plusDays(NewForDays).isBefore(today) then Status.Ready else Status.New(since)
      case Maturity.Unstable => Status.Unstable
      case Maturity.Unfinished => Status.Unfinished
    }

    /** Digital workbooks, native or standalone, are finished, being migrated or unfinished material; every other kind is
      * its own section.
      */
    def section: Section = (kind, maturity) match {
      case (EntryKind.Native(_) | EntryKind.Standalone, Maturity.Ready(_)) => Section.ReadyWorkbooks
      case (EntryKind.Native(_) | EntryKind.Standalone, Maturity.Unstable) => Section.MigratingWorkbooks
      case (EntryKind.Native(_) | EntryKind.Standalone, Maturity.Unfinished) => Section.UnfinishedMaterial
      case (EntryKind.Download, _) => Section.Downloads
      case (EntryKind.Tool, _) => Section.Tools
      case (EntryKind.Demo, _) => Section.Demos
      case (EntryKind.Offer, _) => Section.Offers
    }

    /** Whatever is not part of this site's own workbooks and tools opens in a new tab: another site, and every standalone
      * workbook, which has its own controls and storage even where it lies below the site's root.
      */
    def inNewTab: Boolean = kind == EntryKind.Standalone || (target match {
      case Target.Web(_) => true
      case Target.Page(_) | Target.File(_) => false
    })

    def opening: Option[Opening] = (kind, target) match {
      case _ if inNewTab => Some(Opening.External)
      case (EntryKind.Download, Target.File(path)) => Some(Opening.Download(path.substring(path.lastIndexOf('.') + 1).toUpperCase))
      case _ => None
    }
  }

  private def topic(audiences: Audience*)(tags: Tag*): Topic = Topic(audiences, tags)

  import Audience.*
  import Tag.*

  private def ready(year: Int, month: Int, day: Int): Maturity = Maturity.Ready(LocalDate.of(year, month, day))

  private def workbook(id: String, author: String, image: String, factory: () => WorkbookFactory, maturity: Maturity,
      about: Topic): Entry =
    Entry(id, author, image, Target.Page(SiteRoute.Workbook(id)), EntryKind.Native(factory), maturity, about)

  private def download(id: String, author: String, image: String, file: String, maturity: Maturity, about: Topic): Entry =
    Entry(id, author, image, Target.File(s"resources/workbookpdfs/$file"), EntryKind.Download, maturity, about)

  private def offer(id: String, author: String, image: String, url: String, maturity: Maturity, about: Topic): Entry =
    Entry(id, author, image, Target.Web(url), EntryKind.Offer, maturity, about)

  val entries: Seq[Entry] = List(
    workbook("evacuation", "André Greubel", "img/art/mockup/Evakuierung.jpg", CreateEvacuationWorkbook.apply,
      Maturity.Unstable, topic(LowerSecondary)(Simulation, Society)),
    workbook("plant", "Yanneck Dimitrov", "img/art/mockup/pflanzengiessen.jpg", () => CreatePlantworkshopWorkbook(),
      ready(2026, 5, 28), topic(LowerSecondary)(PhysicalComputing)),
    workbook("blockchain", "Till Favier", "img/art/mockup/Bitcoin.png", CreateBlockchainWorkbook.apply,
      Maturity.Unstable, topic(UpperSecondary)(Blockchain, Society)),
    workbook("images", "Dominic Schattka", "img/art/mockup/Bilderkennung.png", CreateImageRecognitionWorkbook.apply,
      Maturity.Unfinished, topic(UpperSecondary)(Ai)),
    workbook("face-recognition", "Martin Jakobs", "img/art/mockup/gesichtserkennung.jpg", CreateFaceRecognitionWorkbook.apply,
      Maturity.Unfinished, topic(UpperSecondary)(Ai, Society)),
    workbook("monks", "André Greubel", "img/art/mockup/monks-workbook.png", CreateMonksWorkbook.apply,
      Maturity.Unstable, topic(UpperSecondary)(Recursion, Turtle)),
    workbook("embroidery", "André Greubel", "img/art/mockup/Stickmaschine.png", CreateEmbroideryWorkbook.apply,
      Maturity.Unstable, topic(LowerSecondary)(Turtle, PhysicalComputing)),
    workbook("compression", "Yanneck Dimitrov", "img/art/mockup/compression-chatgpt.png", CreateCompressionWorkbook.apply,
      Maturity.Unstable, topic(UpperSecondary)(Compression, Society)),
    workbook("phishing", "Marvin Kretschmer", "img/art/mockup/Phishing.png", CreatePhishingWorkbook.apply,
      Maturity.Unstable, topic(LowerSecondary)(Security)),
    workbook("tracking", "Marisa Breßler", "img/art/mockup/Tracking.png", CreateTrackingWorkbook.apply,
      Maturity.Unfinished, topic(LowerSecondary)(Privacy)),
    workbook("autonomous-weapons", "Marcel Schwericke", "img/art/mockup/Autonom.png", CreateAutonomousWeaponsWorkbook.apply,
      Maturity.Unfinished, topic(UpperSecondary)(Ai, Society)),
    workbook("robot", "André Greubel", "img/art/mockup/robot-workbook.svg", CreateRobotWorkbook.apply,
      Maturity.Unstable, topic(LowerSecondary)(Programming)),
    workbook("primm-python", "Maximilian Droste", "workbookresources/primmPython/turtle-beispielgrafik.jpg",
      () => CreatePrimmPythonWorkbook(PrimmEdition.Course), Maturity.Unstable, topic(LowerSecondary)(Python, Turtle)),
    workbook("primm-python-examples", "Maximilian Droste", "img/art/mockup/caesar-chatgpt.webp",
      () => CreatePrimmPythonWorkbook(PrimmEdition.Examples), Maturity.Unstable, topic(LowerSecondary)(Python, Cryptography)),
    workbook("jpp", "André Greubel", "workbookresources/jpp/isbn-card.svg", CreateJppWorkbook.apply,
      Maturity.Unfinished, topic(University)(Programming, Java, Python)),
    Entry("scratch", "Hoang Tang Griep", "img/art/mockup/scratch-flappy.gif",
      Target.Web("https://tanghoang.github.io/arbeitsheft-digital-scratch/chapter/einleitung"), EntryKind.Standalone,
      ready(2026, 4, 22), topic(LowerSecondary)(Scratch)),
    Entry("qr", "Lucas Reisig", "img/art/mockup/qr-example.png", Target.Web("https://evadid.it/LucasQR/"),
      EntryKind.Standalone, ready(2026, 4, 22), topic(LowerSecondary)(Encoding)),
    Entry("caesar", "Maximilian Droste", "img/art/mockup/caesar-chatgpt.webp",
      Target.File("resources/programs/20260223MaxDrostePrimm/examples.htm"), EntryKind.Standalone, ready(2026, 2, 23),
      topic(LowerSecondary)(Python, Cryptography)),
    Entry("python", "Maximilian Droste", "programs/20260223MaxDrostePrimm/img/turtle-beispielgrafik.jpg",
      Target.File("resources/programs/20260223MaxDrostePrimm/index.htm"), EntryKind.Standalone, ready(2026, 2, 23),
      topic(LowerSecondary)(Python, Turtle)),

    download("evacuation-pdf", "André Greubel", "img/art/mockup/Evakuierung.jpg", "20211110EvakuierungGitterautomat.pdf",
      ready(2021, 11, 10), topic(LowerSecondary)(Simulation)),
    download("visual-novel-pdf", "Alina Verworn", "img/art/mockup/Lovelace.jpg", "20250330ArbeitsheftVisualNovel.pdf",
      ready(2025, 3, 30), topic(LowerSecondary)(Scratch)),
    download("embroidery-pdf", "André Greubel", "img/art/mockup/Stickmaschine.png", "20250402StickmaschineArbeitsheft.pdf",
      ready(2025, 4, 2), topic(LowerSecondary)(Turtle, PhysicalComputing)),
    download("face-recognition-pdf", "Martin Jakobs", "img/art/mockup/gesichtserkennung.jpg",
      "20251117ArbeitsheftGesichtserkennung.zip", ready(2025, 11, 17), topic(UpperSecondary)(Ai, Society)),
    download("autonomous-weapons-pdf", "Marcel Schwericke", "img/art/mockup/Autonom.png",
      "20260907WorkbookAutonomeWaffensysteme.zip", ready(2026, 9, 7), topic(UpperSecondary)(Ai, Society)),
    download("phishing-pdf", "Marvin Kretschmer", "img/art/mockup/Phishing.png", "20260907WorkbookPhishing.zip",
      ready(2026, 9, 7), topic(LowerSecondary)(Security)),
    download("blockchain-pdf", "Till Favier", "img/art/mockup/Bitcoin.png", "20260908WorkbookBitcoin.zip",
      ready(2026, 9, 8), topic(UpperSecondary)(Blockchain, Society)),
    download("images-pdf", "Dominic Schattka", "img/art/mockup/Bilderkennung.png", "20260925Bilderkennung.zip",
      ready(2026, 9, 25), topic(UpperSecondary)(Ai)),
    download("tracking-pdf", "Marisa Breßler", "img/art/mockup/Tracking.png", "20261012TrackingImNetz.zip",
      ready(2026, 10, 12), topic(LowerSecondary)(Privacy)),

    Entry("eva", "André Greubel", "img/art/mockup/eva-ide.png", Target.Page(SiteRoute.Editor(SiteEditor.Eva)),
      EntryKind.Tool, Maturity.Unstable, topic(LowerSecondary)(Programming)),
    Entry("workbook-editor", "André Greubel", "img/art/mockup/workbook-editor.webp", Target.Page(SiteRoute.Editor(SiteEditor.Workbook)),
      EntryKind.Tool, Maturity.Unstable, topic(Teachers)()),
    Entry("netvisard", "Daniela Andres", "img/art/mockup/netvisard.png", Target.Web("https://evadid.it/Netvisard/"),
      EntryKind.Tool, Maturity.Unstable, topic(UpperSecondary)(Ai)),
    Entry("evacuation-grid", "André Greubel", "img/art/mockup/eva2.png", Target.Page(SiteRoute.Editor(SiteEditor.EvacuationGrid)),
      EntryKind.Tool, Maturity.Unstable, topic(LowerSecondary)(Simulation)),
    Entry("evacuation-flow", "André Greubel", "img/art/mockup/eva2.png", Target.Page(SiteRoute.Editor(SiteEditor.EvacuationFlow)),
      EntryKind.Tool, Maturity.Unstable, topic(LowerSecondary)(Simulation)),
    Entry("network-trainer", "Daniela Andres, André Greubel", "img/art/mockup/netvisard.png", Target.Page(SiteRoute.Editor(SiteEditor.NetworkTrainer)),
      EntryKind.Tool, Maturity.Unstable, topic(UpperSecondary)(Ai)),

    Entry(ShapeOfTheDay.page, "André Greubel", "img/art/mockup/shape-of-the-day.png", Target.Page(SiteRoute.ShapeOfTheDay),
      EntryKind.Demo, Maturity.Unstable, topic(LowerSecondary)(Turtle)),
    Entry("workbook-features", "André Greubel", "img/art/mockup/BlockEditor.png", Target.Page(SiteRoute.Workbook(WorkbookRegister.Design)),
      EntryKind.Demo, Maturity.Unstable, topic(Teachers)(Programming)),
    Entry("feedback-demo", "Ultrich Edima Edima", "img/art/mockup/testdemo.jpg", Target.Page(SiteRoute.Tool(SiteTool.FeedbackDemo)),
      EntryKind.Demo, Maturity.Unstable, topic(Teachers)(Programming)),
    Entry("mathworld", "Stephan Schreck", "img/art/mockup/schulgarten.png", Target.File("resources/programs/20260907MathworldMain/dist/index.html"),
      EntryKind.Demo, Maturity.Unstable, topic(Primary)(Mathematics)),
    Entry("cluster-lab", "Daniela Andres", "img/art/mockup/cluster-lab.png", Target.Page(SiteRoute.Editor(SiteEditor.ClusterLab)),
      EntryKind.Demo, Maturity.Unstable, topic(UpperSecondary)(Ai)),
    Entry("github", "Das ganze Team", "img/art/mockup/github.png", Target.Web("https://github.com/greubela/edusquirrel-workbook"),
      EntryKind.Demo, ready(2026, 4, 22), topic(Teachers)(Programming)),

    offer("blockly-games", "Google", "img/art/mockup/blockly-games.svg", "https://blockly.games/", ready(2026, 4, 22),
      topic(LowerSecondary)(Programming)),
    offer("robot-karol", "Robot Karol Online", "img/art/mockup/RobotCarolOnline.png", "https://karol.arrrg.de/", ready(2026, 9, 18),
      topic(LowerSecondary)(Programming)),
    offer("biber", "BWINF", "img/art/mockup/Biber.jpg", "https://bwinf.de/biber/downloads/", ready(2026, 4, 22),
      topic(Primary, LowerSecondary)(Programming)),
    offer("roberta", "Fraunhofer IAIS", "img/art/mockup/roberta.svg",
      "https://roberta-home.de/lehrkraefte/roberta-materialien", ready(2026, 4, 22), topic(LowerSecondary)(PhysicalComputing)),
    offer("inf-schule", "Bildungsserver RLP",
      "img/art/mockup/inf-schule.svg", "https://bildung.rlp.de/informatik/materialien", ready(2026, 4, 22), topic(LowerSecondary, UpperSecondary)(Programming)),
    offer("cs-unplugged", "University of Canterbury", "img/art/mockup/unplugged.png", "https://www.csunplugged.org/en/", ready(2026, 4, 22),
      topic(Primary)(Unplugged)),
    offer("ai-unplugged", "AI Unplugged", "img/art/mockup/aiaffen.jpg", "https://www.aiunplugged.org/", ready(2026, 4, 22),
      topic(LowerSecondary)(Ai, Unplugged)),
    offer("ai-kit", "Universität Würzburg",
      "img/art/mockup/ki-experimentiersatz.png",
      "https://www.informatik.uni-wuerzburg.de/didaktik/aktivitaeten/ki-experimentiersatz/", ready(2026, 9, 7), topic(Primary)(Ai, Unplugged)),
    offer("spioncamp", "Universität Wuppertal", "img/art/mockup/spioncamp.jpg",
      "https://ddi.uni-wuppertal.de/web/website/materialien/spioncamp.html", ready(2026, 4, 22), topic(LowerSecondary)(Security)),
    offer("informatikzentrale", "Informatikzentrale", "img/art/mockup/informatikzentrale.gif",
      "https://www.informatikzentrale.de/top-materialien-informatikunterricht.html", ready(2026, 4, 22), topic(UpperSecondary)(Programming))
  )

  /** The catalogue's sections on `today`: each [[Section]] that has entries, in its order, with its cards from new to
    * unfinished, and in the catalogue's order among equals.
    */
  def sections(today: LocalDate): Seq[(Section, Seq[Entry])] = {
    val ordered = entries.sortBy(entry => (entry.section.ordinal, entry.status(today).ordinal))
    Section.values.toSeq.map(section => section -> ordered.filter(_.section == section)).filter(_._2.nonEmpty)
  }

  /** The entry `id`. */
  def entry(id: String): Option[Entry] = entries.find(_.id == id)
}
