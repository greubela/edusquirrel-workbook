package it.evadid.workbook.content.wip

import it.evadid.core.datastructures.language.AppLanguage.{Danish, English, German}
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookId}
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{LabelType, StoryLabel, TermLabel, TodoLabel}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.interactions.assignment.{AssignmentInteraction, AssignmentItem, AssignmentLayout}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.basic.TextInteraction.TextCheck
import it.evadid.workbook.interactions.table.*
import it.evadid.workbook.session.user.{User, UserId}

/** Marisa Breßler's workbook "Tracking im Netz" (`2026-08-30_Arbeitsheft Tracking.pdf` and its additional material),
  * word for word in the language map `trackingWorkbook`. Its seven chapters are sections, followed by the glossary.
  * Every box of the original is a box: an information box keeps its title, a task box is titled by the task's first
  * sentence, and the text leading to a task opens it. Element IDs are `tracking-<scope>-<name>`, the scope naming the
  * chapter (`s1` … `s7`), boxes ending in `-box`. What differs from the original:
  * [tracking workbook](docs/lookandfeel/workbooks/tracking.md).
  */
case class CreateTrackingWorkbook() extends WorkbookFactory {
  import CreateTrackingWorkbook.*

  override val workbookId: WorkbookId = WorkbookId("workbookTracking")

  override val languages: LanguageConfig = LanguageConfig(List(German, English, Danish), Some(German))

  /** `tracking-<scope>-<name>`, without repeating the scope that most keys start with. */
  private def eid(scope: String, name: String) =
    ElementId(s"tracking-$scope-${nameFromKey(name).stripPrefix(s"$scope-")}")

  private def text(scope: String, key: String): WorkbookElement = textAs(scope, key, key)

  /** The text `key` under the name `name`, for a text shown more than once in a chapter. */
  private def textAs(scope: String, name: String, key: String): WorkbookElement = contentDisplay(eid(scope, name), group + "/" + key)

  private def box(scope: String, name: String, title: String, elements: WorkbookElement*): WorkbookElement =
    container(eid(scope, s"$name-box"), group + "/" + title, elements)

  /** An information box of the original: the text `key` under the heading `<key>Title`, coloured by `label`. */
  private def info(scope: String, key: String, label: LabelType = TermLabel): WorkbookElement =
    labeledInstruction(eid(scope, s"$key-box"), group + "/" + s"${key}Title", group + "/" + key, label)

  /** An information box whose text is followed by pictures: `parts` in order under `title`. */
  private def infoOf(scope: String, name: String, title: String, label: LabelType, parts: WorkbookElement*): WorkbookElement =
    labeledGroup(eid(scope, s"$name-box"), group + "/" + title, parts, label)

  /** The chapter's opening box, the scene its tasks start from. */
  private def intro(scope: String, key: String): WorkbookElement =
    labeledInstruction(eid(scope, s"$key-box"), group + "/introTitle", group + "/" + key, StoryLabel)

  /** A box titled by `<name>Title`, showing `lead` keys before and the task text `<name>` (where the original has
    * more than one sentence) after the title. */
  private def task(scope: String, name: String, lead: Seq[String], hasText: Boolean, elements: WorkbookElement*): WorkbookElement =
    box(scope, name, s"${name}Title", (lead.map(text(scope, _)) ++ Option.when(hasText)(text(scope, name)) ++ elements)*)

  private def answer(scope: String, name: String, check: Option[TextCheck] = None, hints: Seq[String] = Nil): WorkbookElement =
    TextInteraction(eid(scope, s"$name-answer"), check, hintCards = hints.map(id))

  /** A task answered in free text. */
  private def written(scope: String, name: String, lead: String*): WorkbookElement =
    task(scope, name, lead, hasText = false, answer(scope, name))

  private def writtenWithText(scope: String, name: String, lead: String*): WorkbookElement =
    task(scope, name, lead, hasText = true, answer(scope, name))

  /** Questions of one task, each followed by its answer. */
  private def questions(scope: String, keys: String*): Seq[WorkbookElement] =
    keys.flatMap(key => List(text(scope, key), answer(scope, key)))

  /** A table captioned by its box's title. */
  private def table(scope: String, name: String, rowHeader: Option[String], rows: Seq[String], columns: Seq[String],
      cells: Seq[Seq[AnswerTableCell]] = Nil): AnswerTableInteraction =
    AnswerTableInteraction(eid(scope, s"$name-table"), id(s"${name}Title"), rows.map(id), columns.map(id),
      if cells.isEmpty then rows.map(_ => columns.map(_ => EditableTableCell())) else cells, rowHeader.map(id))

  /** Each statement rated on the same categories, graded where `expected` is given. */
  private def scale(scope: String, name: String, statements: Seq[String], categories: Seq[String],
      expected: Option[Seq[Int]]): AssignmentInteraction =
    AssignmentInteraction(eid(scope, s"$name-scale"), None, statements.map(key => AssignmentItem(WorkbookContent(id(key)))),
      categories.map(key => WorkbookContent(id(key))), expected, layout = AssignmentLayout.Scale)

  /** Terms connected with descriptions by lines; `expected` names each term's description. */
  private def matching(scope: String, name: String, items: Seq[String], categories: Seq[String], expected: Seq[Int]): AssignmentInteraction =
    AssignmentInteraction.matching(eid(scope, s"$name-matching"), None, items.map(key => WorkbookContent(id(key))),
      categories.map(key => WorkbookContent(id(key))), Some(expected))

  /** A gap text's gaps as rows, each filled with one of `words`; `expected` is the right word of each gap. */
  private def gaps(scope: String, name: String, words: Seq[String], expected: Seq[String]): AnswerTableInteraction =
    table(scope, name, None, expected.indices.map(i => s"gap${i + 1}"), List("gapTerm"),
      expected.map(word => List(EditableTableCell.choice(words.map(id), Some(id(word))))))

  /** An advertising profile: a guess and its certainty per category. */
  private def profile(scope: String, name: String): AnswerTableInteraction =
    table(scope, name, Some("category"), profileCategories, List("guesses", "certainty"),
      profileCategories.map(_ => List(EditableTableCell(), certainty)))

  override def createWorkbook: Workbook = workbook(group + "/title", List(yourData, cookies, thirdParty, banners,
    fingerprinting, protection, reflection, glossary), User("Marisa Breßler", UserId("author-tracking-marisa-bressler"), ""))

  private def section(name: String, elements: WorkbookElement*): WorkbookSection =
    section(ElementId(s"tracking-$name"), group + "/" + s"${name}Title", elements)

  private def yourData = {
    val s = "s1"
    def marking(person: String) = task(s, s"s1Mark$person", Nil, hasText = false, textAs(s, s"s1Mark$person", "s1Mark"), text(s, s"s1Queries$person"),
      labeledInstruction(eid(s, s"todo-$person"), group + "/todoTitle", group + "/todoUnderline", TodoLabel))
    def profiling(person: String) = task(s, s"s1Profile$person", Nil, hasText = false, textAs(s, s"s1Profile$person", "s1Profile"),
      profile(s, s"s1Profile$person"), textAs(s, s"s1Profile$person-legend", "certaintyLegend"))
    section(s,
      intro(s, "s1Intro"),
      task(s, "s1Info", Nil, hasText = true, table(s, "s1Info", Some("nr"), numbers(3), List("information"))),
      infoOf(s, "example", "s1ExampleTitle", TermLabel, text(s, "s1Example"), text(s, "s1HistoryA"), text(s, "s1ProfileA"),
        text(s, "certaintyLegend")),
      marking("B"), profiling("B"), marking("C"), profiling("C"),
      task(s, "s1Ads", Nil, hasText = true, text(s, "s1AdsImage"),
        table(s, "s1Ads", Some("ad"), (1 to 9).map(i => s"ad$i"), List("persons"))),
      task(s, "s1Reasons", Nil, hasText = false, table(s, "s1Reasons", Some("ad"), List("ad2", "ad6"), List("reason"))),
      task(s, "s1Hide", Nil, hasText = false, (text(s, "s1HideText") +: questions(s, "s1HideQ1", "s1HideQ2", "s1HideQ3"))*))
  }

  private def cookies = {
    val s = "s2"
    section(s,
      intro(s, "s2Intro"),
      text(s, "s2ClientServer"),
      task(s, "s2Match", Nil, hasText = true, matching(s, "s2Match",
        List("termClient", "termServer", "termRequest", "termResponse", "termHttp"), (1 to 5).map(i => s"s2Desc$i"), List(2, 0, 4, 1, 3))),
      info(s, "s2State"),
      writtenWithText(s, "s2Assign"),
      text(s, "s2Stateless"),
      task(s, "s2Problems", Nil, hasText = true, answer(s, "s2Problems", hints = List("s2ProblemsHint"))),
      info(s, "s2Session"),
      writtenWithText(s, "s2Extend"),
      info(s, "s2Cookie"),
      task(s, "s2Gaps", Nil, hasText = true, gaps(s, "s2Gaps", cookieWords,
        List("wordCookie", "wordBrowser", "wordStores", "wordSends", "wordSession", "wordStorage"))),
      info(s, "s2PartsBox"),
      task(s, "s2Parts", Nil, hasText = true, table(s, "s2Parts", Some("part"),
        List("partNameValue", "partDomain", "partPath", "partLifetime", "partSecurity"), List("explanation", "examples"))),
      task(s, "s2Purpose", Nil, hasText = true, matching(s, "s2Purpose",
        List("cookieBasket", "cookieLogin", "cookieLanguage", "cookieAnalytics", "cookieFont"),
        List("purposeLanguage", "purposeLogin", "purposeAnalytics", "purposeFont", "purposeBasket"), List(4, 1, 0, 2, 3))),
      info(s, "s2Storage"),
      task(s, "s2Where", Nil, hasText = false, table(s, "s2Where", Some("cookie"), List("cookieFont", "cookieBasket"),
        List("storedClient", "storedServer"))),
      task(s, "s2Wiki", Nil, hasText = true, table(s, "s2Wiki", Some("nr"), numbers(3), List("cookie", "serverStorageNeeded", "purposeGuess"),
        List.fill(3)(List(EditableTableCell(), yesNo(), EditableTableCell()))), text(s, "s2WikiImage")),
      task(s, "s2Mindmap", Nil, hasText = false, table(s, "s2Mindmap", None,
        List("mindWhat", "mindWhy", "mindSend", "mindUse", "mindProperties", "mindSession"), List("cookies"))))
  }

  private def thirdParty = {
    val s = "s3"
    val sites = List("domMusiknews", "domSchuhshop", "domApotheke", "domRezeptewelt")
    section(s,
      intro(s, "s3Intro"),
      labeledInstruction(eid(s, "example-box"), group + "/exampleTitle", group + "/s3Example", TermLabel),
      written(s, "s3Free"),
      text(s, "s3ModelsLead"),
      box(s, "s3Models", "fillTable", AnswerTableInteraction(eid(s, "s3Models-table"), id("fillTable"),
        List("modelSubscription", "modelDonation", "modelAdvertising").map(id), List("whoPays", "advantage", "disadvantage").map(id),
        List.fill(3)(List.fill(3)(EditableTableCell())), Some(id("model")))),
      box(s, "s3Calc", "calculate",
        text(s, "s3CalcSubscription"), textAs(s, "s3CalcSubscription-label", "calculation"), answer(s, "s3CalcSubscription"),
        text(s, "s3SubscribersResult"), answer(s, "s3Subscribers", Some(TextCheck(List("1440", "1.440", "1,440")))),
        text(s, "s3CalcAds"), textAs(s, "s3CalcAds-label", "calculation"), answer(s, "s3CalcAds"),
        text(s, "s3UsersResult"), answer(s, "s3Users", Some(TextCheck(List("10000", "10.000", "10,000"), Some(id("s3UsersExplanation")))))),
      written(s, "s3Pay", "s3PayLead"),
      written(s, "s3Choose"),
      info(s, "s3Tracking"),
      task(s, "s3Domains", List("s3DomainsLead"), hasText = true, table(s, "s3Domains", Some("domain"),
        List("domMusiknews", "domWerbung24", "domLogin", "domAnalytics", "domVideoplayer"), List("belongsDirectly", "possiblePurpose"),
        List(true, false, true, false, false).map(own => List(yesNo(Some(own)), EditableTableCell())))),
      infoOf(s, "parties", "s3PartiesTitle", TermLabel, text(s, "s3Parties"), text(s, "s3PartiesImage")),
      box(s, "s3Track", "fillTable", text(s, "s3TrackLead"), AnswerTableInteraction(eid(s, "s3Track-table"), id("fillTable"),
        numbers(4).map(id), List("youVisit", "embeddedThirdParty", "sentCookie", "thirdPartyRecognises").map(id),
        sites.zipWithIndex.map { (site, index) =>
          List(FixedTableCell(id(site)), FixedTableCell(id("domWerbung24")),
            if index == 0 then FixedTableCell(id("werbeId")) else EditableTableCell(Some(List("werbe_id=58"))), EditableTableCell())
        }, Some(id("step")))),
      written(s, "s3Explain"),
      task(s, "s3Args", Nil, hasText = true, table(s, "s3Args", Some("nr"), numbers(5), List("pro", "contra"))),
      written(s, "s3Position"))
  }

  private def banners = {
    val s = "s4"
    val criteria = List("criterionEasy", "criterionPreselected", "criterionPurposes", "criterionChoice")
    section(s,
      infoOf(s, "intro", "introTitle", StoryLabel, text(s, "s4Intro"), text(s, "s4BannerImage"), text(s, "s4IntroEnd")),
      task(s, "s4Describe", Nil, hasText = false, questions(s, "s4Describe1", "s4Describe2", "s4Describe3", "s4Describe4")*),
      task(s, "s4TrueFalse", Nil, hasText = false,
        scale(s, "s4TrueFalse", (1 to 4).map(i => s"s4Statement$i"), List("true", "false"), Some(List(0, 0, 1, 1)))),
      written(s, "s4Easier"),
      task(s, "s4Necessary", List("s4NecessaryLead"), hasText = true, table(s, "s4Necessary", Some("cookie"),
        List("cLogin", "cAnalysis", "cLanguage", "cBasket", "cProfile"), List("assessment", "reason"),
        List.fill(5)(List(EditableTableCell.choice(List(id("ratherNecessary"), id("ratherNotNecessary"))), EditableTableCell())))),
      info(s, "s4Kinds"),
      task(s, "s4Banners", List("s4BannersLead", "s4BannerA", "s4BannerB", "s4BannerC"), hasText = false,
        table(s, "s4Banners", None, criteria, List("bannerA", "bannerB", "bannerC"), criteria.map(_ => List.fill(3)(mark())))),
      task(s, "s4Fair", Nil, hasText = false, questions(s, "s4Fairest", "s4Problematic")*),
      info(s, "s4Gdpr"),
      task(s, "s4Requirements", Nil, hasText = false, matching(s, "s4Requirements", (1 to 4).map(i => s"s4Req$i"),
        List("informed", "voluntary", "active", "revocable"), List(1, 0, 2, 3))),
      task(s, "s4Court", List("s4CourtLead"), hasText = false, answer(s, "s4Court"), text(s, "s4CourtInfo")),
      info(s, "s4Dark"),
      task(s, "s4Steps", Nil, hasText = true, text(s, "s4DarkPattern1"), answer(s, "s4Step1"),
        text(s, "s4AfterHere"), text(s, "s4DarkPattern2"), answer(s, "s4Step2"),
        text(s, "s4AfterNext"), text(s, "s4DarkPattern3"), answer(s, "s4Step3")),
      task(s, "s4Research", Nil, hasText = true, (table(s, "s4Research", Some("nr"), numbers(5),
        List("website", "darkPatternsUsed", "voluntary", "active", "informed", "revocable"),
        List.fill(5)(List(EditableTableCell(), EditableTableCell()) ++ List.fill(4)(yesNo()))) +:
        siteScreenshots.map(key => text(s, key)))*),
      written(s, "s4Judge"))
  }

  private def fingerprinting = {
    val s = "s5"
    val both = List(true, true)
    section(s,
      intro(s, "s5Intro"),
      task(s, "s5Match", List("s5Visits"), hasText = true, table(s, "s5Match", Some("visitDay2"), numbers(4), List("visitDay1", "reason"),
        List("D", "C", "A", "B").map(visit => List(EditableTableCell.choice("ABCD".map(v => id(s"visit$v")), Some(id(s"visit$visit"))),
          EditableTableCell())))),
      info(s, "s5Frequencies"),
      box(s, "s5Questions", "answerQuestions",
        text(s, "s5Q1"), answer(s, "s5Q1", Some(TextCheck(List("Chrome")))),
        text(s, "s5Q2"), answer(s, "s5Q2", Some(TextCheck(List("375 x 812", "375x812", "375 × 812", "375×812")))),
        text(s, "s5Q3"), answer(s, "s5Q3", Some(TextCheck(List("Deutsch", "German", "Tysk")))),
        text(s, "s5Q4"), answer(s, "s5Q4")),
      box(s, "s5Calc", "calculate", text(s, "s5Calc"), text(s, "s5CalcResult"), answer(s, "s5Calc", Some(TextCheck(List("1"))))),
      written(s, "s5More"),
      info(s, "s5Fingerprinting"),
      task(s, "s5Gaps", Nil, hasText = true, gaps(s, "s5Gaps", fingerprintWords,
        List("wordFeatures", "wordFingerprint", "wordCompared", "wordRecognise"))),
      task(s, "s5Cross", Nil, hasText = true, table(s, "s5Cross", Some("statement"), (1 to 6).map(i => s"s5Cross$i"),
        List("cookies", "fingerprinting"),
        List(List(true, false), both, List(false, true), both, List(true, false), List(false, true))
          .map(_.map(applies => mark(Some(applies)))))),
      task(s, "s5Compare", Nil, hasText = true, table(s, "s5Compare", Some("category"),
        List("basicIdea", "storageLocation", "visibility", "deletability", "controllability"), List("cookies", "fingerprinting"))),
      task(s, "s5Friend", List("s5FriendLead"), hasText = true, answer(s, "s5Friend")))
  }

  private def protection = {
    val s = "s6"
    def measure(i: Int) = labeledInstruction(eid(s, s"measure$i-box"), group + s"/measure${i}Title", group + s"/measure$i", TermLabel)
    def person(name: String, key: String) = labeledInstruction(eid(s, s"$name-box"), group + "/" + name, group + "/" + key, StoryLabel)
    val measures = List("rateBanner", "rateDelete", "ratePrivate", "rateOnClose", "rateBlock")
    section(s,
      text(s, "s6Lead"), person("mira", "s6Mira"), person("lio", "s6Lio"), person("han", "s6Han"),
      writtenWithText(s, "s6Behaviour"),
      measure(1),
      task(s, "s6Game", Nil, hasText = true),
      written(s, "s6Disadvantage"),
      measure(2),
      task(s, "s6Delete", Nil, hasText = true, text(s, "s6DeleteImage")),
      written(s, "s6Compare12"),
      measure(3),
      written(s, "s6Compare23"),
      task(s, "s6Setting", Nil, hasText = true, text(s, "s6SettingImage")),
      measure(4),
      box(s, "s6Questions", "answerQuestions", questions(s, "s6Q1", "s6Q2")*),
      writtenWithText(s, "s6Check"),
      task(s, "s6Rate", Nil, hasText = true, table(s, "s6Rate", Some("measure"), measures,
        List("effectiveness", "effort", "suitability"), measures.map(_ => List.fill(3)(rating)))),
      writtenWithText(s, "s6Recommend"),
      writtenWithText(s, "s6Plan"),
      text(s, "s6Extra"),
      task(s, "s6Terms", Nil, hasText = false, matching(s, "s6Terms", (1 to 4).map(i => s"s6Way$i"),
        List("standardisation", "randomisation", "standardBrowser", "reduction"), List(3, 0, 2, 1))),
      info(s, "s6Perfect"),
      task(s, "s6Disadvantages", Nil, hasText = false, scale(s, "s6Disadvantages", (1 to 4).map(i => s"s6Con$i"),
        List("reduction", "standardisation", "randomisation"), Some(List(1, 2, 1, 0)))),
      writtenWithText(s, "s6Test"),
      writtenWithText(s, "s6Choose"),
      writtenWithText(s, "s6Do"))
  }

  private def reflection = {
    val s = "s7"
    section(s, task(s, "s7Reflect", Nil, hasText = true, questions(s, "s7Q1", "s7Q2", "s7Q3", "s7Q4")*))
  }

  private def glossary = section(ElementId("tracking-glossary"), group + "/glossaryTitle",
    List(labeledInstruction(ElementId("tracking-glossary-box"), group + "/glossaryTitle", group + "/glossary", TermLabel)))
}

object CreateTrackingWorkbook {
  val group = "trackingWorkbook"

  private def id(key: String) = LanguageMapContentId(s"$group/$key")

  private def numbers(count: Int): Seq[String] = (1 to count).map(i => s"row$i")

  private def yesNo(expected: Option[Boolean] = None): EditableTableCell =
    EditableTableCell.choice(List(id("yes"), id("no")), expected.map(yes => id(if yes then "yes" else "no")))

  /** A tick box of the original: ticked or not, right where `expected` is given. */
  private def mark(expected: Option[Boolean] = None): EditableTableCell =
    EditableTableCell.choice(List(id("checkMark"), id("crossMark")), expected.map(ticked => id(if ticked then "checkMark" else "crossMark")))

  /** A rating by the faces of the original, from good to poor. */
  private val rating: EditableTableCell =
    EditableTableCell.choice(List("ratingGood", "ratingMedium", "ratingPoor").map(id))

  /** The original's three faces of certainty, from sure to unsure. */
  private val certainty: EditableTableCell =
    EditableTableCell.choice(List("certaintyHigh", "certaintyMedium", "certaintyLow").map(id))

  private val profileCategories = List("interests", "purchases", "situation", "ageGroup", "residence", "problems")

  private val cookieWords = List("wordBrowser", "wordCookie", "wordSends", "wordSession", "wordStorage", "wordStores")

  private val fingerprintWords = List("wordFingerprint", "wordFeatures", "wordCompared", "wordRecognise")

  private val siteScreenshots =
    List("Wetter", "Google", "Dm", "Stw1", "Stw2", "Jmw", "Amazon", "Rki").map(site => s"s4Site$site")
}
