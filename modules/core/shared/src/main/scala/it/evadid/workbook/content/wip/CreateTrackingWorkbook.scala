package it.evadid.workbook.content.wip

import it.evadid.workbook.content.SharedHeadings
import it.evadid.workbook.interactions.basic.NumberInteraction
import it.evadid.core.datastructures.language.AppLanguage.{Danish, English, German}
import it.evadid.core.datastructures.language.LanguageConfig
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookId}
import it.evadid.workbook.abstractions.grading.{AcceptedAnswer, NumberMode}
import it.evadid.workbook.abstractions.grading.AcceptedAnswer.Number
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{StoryLabel, TermLabel}
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.interactions.assignment.AssignmentInteraction
import it.evadid.workbook.interactions.basic.TextInteraction.TextCheck
import it.evadid.workbook.interactions.imageMarks.ImageMarksInteraction
import it.evadid.workbook.interactions.table.*
import it.evadid.workbook.session.user.{User, UserId}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.display.LabeledWorkbookElement
import it.evadid.workbook.elements.structure.ExerciseContainer
import it.evadid.workbook.elements.structure.WorkbookSection
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.elements.WorkbookContent

/** Marisa Breßler's workbook "Tracking im Netz" (`2026-08-30_Arbeitsheft Tracking.pdf` and its additional material),
  * word for word in the language map `trackingWorkbook`. Its seven chapters are sections, followed by the glossary.
  * Every box of the original is a box: an information box keeps its title, a task box has a short title and its text
  * opens with the task sentence, after the text leading to it. The scope of an element ID
  * names the chapter (`s1` … `s7`). What differs from the original:
  * [tracking workbook](docs/lookandfeel/workbooks/tracking.md).
  */
case class CreateTrackingWorkbook() extends WorkbookFactory {
  import CreateTrackingWorkbook.*

  private val group = "trackingWorkbook"

  private val key = LanguageMapContentId.inGroup(group)

  override val workbookId: WorkbookId = WorkbookId("workbookTracking")

  override val languages: LanguageConfig = LanguageConfig(List(German, English, Danish), Some(German))

  /** A rating by the faces of the original, from good to poor. */
  private val rating: EditableTableCell =
    EditableTableCell.choice(List(key("ratingGood"), key("ratingMedium"), key("ratingPoor")))

  /** The original's three faces of certainty, from sure to unsure. */
  private val certainty: EditableTableCell =
    EditableTableCell.choice(List(key("certaintyHigh"), key("certaintyMedium"), key("certaintyLow")))

  /** A gap text's gaps connected with the given `words`; `expected` is the right word of each gap. */
  private def gaps(elementId: ElementId, words: Seq[String], expected: Seq[String]): AssignmentInteraction =
    AssignmentInteraction.matching(elementId, None, expected.indices.map(i => WorkbookContent(key(s"gap${i + 1}"))),
      words.map(word => WorkbookContent(key(word))), Some(expected.map(words.indexOf)))

  /** An advertising profile: a guess and its certainty per category. */
  private def profile(elementId: ElementId, name: String): AnswerTableInteraction =
    AnswerTableInteraction(elementId, key(s"${name}Title"), profileCategories.map(key), List(key("guesses"), key("certainty")),
      profileCategories.map(_ => List(EditableTableCell(), certainty)), Some(key("category")))

  override def createWorkbook: Workbook = workbook(key("title"), List(yourData, cookies, thirdParty, banners,
    fingerprinting, protection, reflection, glossary), User("Marisa Breßler", UserId("author-tracking-marisa-bressler"), ""))

  private def yourData = {
    def marking(person: String) = {
      val name = person.toLowerCase
      ExerciseContainer(ElementId(s"tracking-s1-mark-$name-box"), key(s"s1Mark${person}Title"), List(
        ContentDisplay.text(ElementId(s"tracking-s1-mark-$name"), key(s"s1Mark$person")),
        AssignmentInteraction.matching(ElementId(s"tracking-s1-mark-$name-matching"), None,
          (1 to 10).map(i => WorkbookContent(key(s"s1Query$person$i"))), profileCategories.map(c => WorkbookContent(key(c))), None)))
    }
    def profiling(person: String) = {
      val name = person.toLowerCase
      ExerciseContainer(ElementId(s"tracking-s1-profile-$name-box"), key(s"s1Profile${person}Title"), List(
        ContentDisplay.text(ElementId(s"tracking-s1-profile-$name"), key(s"s1Profile$person")),
        profile(ElementId(s"tracking-s1-profile-$name-table"), s"s1Profile$person"),
        ContentDisplay.text(ElementId(s"tracking-s1-profile-$name-legend"), key("certaintyLegend"))))
    }
    WorkbookSection.titled(ElementId("tracking-s1"), key("s1Title"), List(
      ExerciseContainer(ElementId("tracking-s1-info-box"), key("s1InfoTitle"), List(
        LabeledWorkbookElement.text(ElementId("tracking-s1-intro-box"), key("introTitle"), key("s1Intro"), StoryLabel),
        ContentDisplay.text(ElementId("tracking-s1-info"), key("s1Info")),
        AnswerTableInteraction.editable(ElementId("tracking-s1-info-table"), key("s1InfoTitle"), (1 to 3).map(i => key(s"row$i")), List(key("information")), Some(key("nr"))))),
      ExerciseContainer(ElementId("tracking-s1-person-a-box"), key("s1PersonATitle"), List(
        LabeledWorkbookElement.group(ElementId("tracking-s1-example-box"), key("s1ExampleTitle"), TermLabel, List(
          ContentDisplay.text(ElementId("tracking-s1-example"), key("s1Example")),
          ContentDisplay.text(ElementId("tracking-s1-history-a"), key("s1HistoryA")),
          ContentDisplay.text(ElementId("tracking-s1-profile-a"), key("s1ProfileA")),
          ContentDisplay.text(ElementId("tracking-s1-certainty-legend"), key("certaintyLegend")))))),
      marking("B"),
      profiling("B"),
      marking("C"),
      profiling("C"),
      ExerciseContainer(ElementId("tracking-s1-ads-box"), key("s1AdsTitle"), List(
        ContentDisplay.text(ElementId("tracking-s1-ads"), key("s1Ads")),
        ContentDisplay.text(ElementId("tracking-s1-ads-image"), key("s1AdsImage")),
        AnswerTableInteraction.editable(ElementId("tracking-s1-ads-table"), key("s1AdsTitle"), (1 to 9).map(i => s"ad$i").map(key), List(key("persons")), Some(key("ad"))))),
      ExerciseContainer(ElementId("tracking-s1-reasons-box"), key("s1ReasonsTitle"), List(
        ContentDisplay.text(ElementId("tracking-s1-reasons"), key("s1Reasons")),
        AnswerTableInteraction.editable(ElementId("tracking-s1-reasons-table"), key("s1ReasonsTitle"), List(key("ad2"), key("ad6")), List(key("reason")), Some(key("ad"))))),
      ExerciseContainer(ElementId("tracking-s1-hide-box"), key("s1HideTitle"), List(ContentDisplay.text(ElementId("tracking-s1-hide"), key("s1Hide"))) ++ (ContentDisplay.text(ElementId("tracking-s1-hide-text"), key("s1HideText")) +:
        (TextInteraction.question(key("s1HideQ1"), ElementId("tracking-s1-hide-q1-answer")) ++
          TextInteraction.question(key("s1HideQ2"), ElementId("tracking-s1-hide-q2-answer")) ++
          TextInteraction.question(key("s1HideQ3"), ElementId("tracking-s1-hide-q3-answer")))))))
  }

  private def cookies = {
    WorkbookSection.titled(ElementId("tracking-s2"), key("s2Title"), List(
      ExerciseContainer(ElementId("tracking-s2-match-box"), key("s2MatchTitle"), List(
        LabeledWorkbookElement.text(ElementId("tracking-s2-intro-box"), key("introTitle"), key("s2Intro"), StoryLabel),
        ContentDisplay.text(ElementId("tracking-s2-client-server"), key("s2ClientServer")),
        ContentDisplay.text(ElementId("tracking-s2-match"), key("s2Match")),
        AssignmentInteraction.matching(ElementId("tracking-s2-match-matching"), None, List(WorkbookContent(key("termClient")), WorkbookContent(key("termServer")), WorkbookContent(key("termRequest")), WorkbookContent(key("termResponse")), WorkbookContent(key("termHttp"))), (1 to 5).map(i => s"s2Desc$i").map(k => WorkbookContent(key(k))), Some(List(2, 0, 4, 1, 3))))),
      ExerciseContainer(ElementId("tracking-s2-assign-box"), key("s2AssignTitle"), List(
        LabeledWorkbookElement.term(ElementId("tracking-s2-state-box"), key("s2State")),
        ContentDisplay.text(ElementId("tracking-s2-assign"), key("s2Assign")),
        TextInteraction(ElementId("tracking-s2-assign-answer")))),
      ExerciseContainer(ElementId("tracking-s2-problems-box"), key("s2ProblemsTitle"), List(
        ContentDisplay.text(ElementId("tracking-s2-stateless"), key("s2Stateless")),
        ContentDisplay.text(ElementId("tracking-s2-problems"), key("s2Problems")),
        TextInteraction(ElementId("tracking-s2-problems-answer"), hintCards = List(key("s2ProblemsHint"))))),
      ExerciseContainer(ElementId("tracking-s2-extend-box"), key("s2ExtendTitle"), List(
        LabeledWorkbookElement.term(ElementId("tracking-s2-session-box"), key("s2Session")),
        ContentDisplay.text(ElementId("tracking-s2-extend"), key("s2Extend")),
        TextInteraction(ElementId("tracking-s2-extend-answer")))),
      ExerciseContainer(ElementId("tracking-s2-gaps-box"), key("s2GapsTitle"), List(
        LabeledWorkbookElement.term(ElementId("tracking-s2-cookie-box"), key("s2Cookie")),
        ContentDisplay.text(ElementId("tracking-s2-gaps"), key("s2Gaps")),
        gaps(ElementId("tracking-s2-gaps-matching"), cookieWords, List("wordCookie", "wordBrowser", "wordStores", "wordSends", "wordSession", "wordStorage")))),
      ExerciseContainer(ElementId("tracking-s2-parts-box"), key("s2PartsTitle"), List(
        LabeledWorkbookElement.term(ElementId("tracking-s2-parts-box-box"), key("s2PartsBox")),
        ContentDisplay.text(ElementId("tracking-s2-parts"), key("s2Parts")),
        AnswerTableInteraction.editable(ElementId("tracking-s2-parts-table"), key("s2PartsTitle"), List(key("partNameValue"), key("partDomain"), key("partPath"), key("partLifetime"), key("partSecurity")), List(key("explanation"), key("examples")), Some(key("part"))))),
      ExerciseContainer(ElementId("tracking-s2-purpose-box"), key("s2PurposeTitle"), List(
        ContentDisplay.text(ElementId("tracking-s2-purpose"), key("s2Purpose")),
        AssignmentInteraction.matching(ElementId("tracking-s2-purpose-matching"), None, List(WorkbookContent(key("cookieBasket")), WorkbookContent(key("cookieLogin")), WorkbookContent(key("cookieLanguage")), WorkbookContent(key("cookieAnalytics")), WorkbookContent(key("cookieFont"))), List(WorkbookContent(key("purposeLanguage")), WorkbookContent(key("purposeLogin")), WorkbookContent(key("purposeAnalytics")), WorkbookContent(key("purposeFont")), WorkbookContent(key("purposeBasket"))), Some(List(4, 1, 0, 2, 3))))),
      ExerciseContainer(ElementId("tracking-s2-where-box"), key("s2WhereTitle"), List(
        LabeledWorkbookElement.term(ElementId("tracking-s2-storage-box"), key("s2Storage")),
        ContentDisplay.text(ElementId("tracking-s2-where"), key("s2Where")),
        AnswerTableInteraction.editable(ElementId("tracking-s2-where-table"), key("s2WhereTitle"), List(key("cookieFont"), key("cookieBasket")), List(key("storedClient"), key("storedServer")), Some(key("cookie"))))),
      ExerciseContainer(ElementId("tracking-s2-wiki-box"), key("s2WikiTitle"), List(
        ContentDisplay.text(ElementId("tracking-s2-wiki"), key("s2Wiki")),
        AnswerTableInteraction(ElementId("tracking-s2-wiki-table"), key("s2WikiTitle"), (1 to 3).map(i => key(s"row$i")), List(key("cookie"), key("serverStorageNeeded"), key("purposeGuess")), List.fill(3)(List(EditableTableCell(), EditableTableCell.binary(key("yes"), key("no")), EditableTableCell())), Some(key("nr"))),
        ContentDisplay.text(ElementId("tracking-s2-wiki-image"), key("s2WikiImage")))),
      ExerciseContainer(ElementId("tracking-s2-mindmap-box"), key("s2MindmapTitle"), List(
        ContentDisplay.text(ElementId("tracking-s2-mindmap"), key("s2Mindmap")),
        AnswerTableInteraction.editable(ElementId("tracking-s2-mindmap-table"), key("s2MindmapTitle"), List(key("mindWhat"), key("mindWhy"), key("mindSend"), key("mindUse"), key("mindProperties"), key("mindSession")), List(key("cookies")))))))
  }

  private def thirdParty = {
    val sites = List("domMusiknews", "domSchuhshop", "domApotheke", "domRezeptewelt")
    WorkbookSection.titled(ElementId("tracking-s3"), key("s3Title"), List(
      ExerciseContainer(ElementId("tracking-s3-free-box"), key("s3FreeTitle"), List(
        LabeledWorkbookElement.text(ElementId("tracking-s3-intro-box"), key("introTitle"), key("s3Intro"), StoryLabel),
        LabeledWorkbookElement.text(ElementId("tracking-s3-example-box"), SharedHeadings.example, key("s3Example"), TermLabel),
        ContentDisplay.text(ElementId("tracking-s3-free"), key("s3Free")),
        TextInteraction(ElementId("tracking-s3-free-answer")))),
      ExerciseContainer(ElementId("tracking-s3-models-box"), key("s3ModelsTitle"), List(
        ContentDisplay.text(ElementId("tracking-s3-models-lead"), key("s3ModelsLead")),
        ContentDisplay.text(ElementId("tracking-s3-models"), key("s3Models")),
        AnswerTableInteraction(ElementId("tracking-s3-models-table"), key("s3ModelsTitle"),
        List("modelSubscription", "modelDonation", "modelAdvertising").map(key), List("whoPays", "advantage", "disadvantage").map(key),
        List.fill(3)(List.fill(3)(EditableTableCell())), Some(key("model"))))),
      ExerciseContainer(ElementId("tracking-s3-calc-box"), key("s3CalcTitle"), List(
        ContentDisplay.text(ElementId("tracking-s3-calc"), key("s3Calc")),
        ContentDisplay.text(ElementId("tracking-s3-calc-subscription"), key("s3CalcSubscription")),
        ContentDisplay.text(ElementId("tracking-s3-calc-subscription-label"), key("calculation")),
        TextInteraction(ElementId("tracking-s3-calc-subscription-answer")),
        ContentDisplay.text(ElementId("tracking-s3-subscribers-result"), key("s3SubscribersResult")),
        NumberInteraction(ElementId("tracking-s3-subscribers-answer"), NumberMode.Integer, Some(TextCheck(List(Number(1440))))),
        ContentDisplay.text(ElementId("tracking-s3-calc-ads"), key("s3CalcAds")),
        ContentDisplay.text(ElementId("tracking-s3-calc-ads-label"), key("calculation")),
        TextInteraction(ElementId("tracking-s3-calc-ads-answer")),
        ContentDisplay.text(ElementId("tracking-s3-users-result"), key("s3UsersResult")),
        NumberInteraction(ElementId("tracking-s3-users-answer"), NumberMode.Integer, Some(TextCheck(List(Number(10000)), Some(key("s3UsersExplanation"))))))),
      ExerciseContainer(ElementId("tracking-s3-pay-box"), key("s3PayTitle"), List(
        ContentDisplay.text(ElementId("tracking-s3-pay-lead"), key("s3PayLead")),
        ContentDisplay.text(ElementId("tracking-s3-pay"), key("s3Pay")),
        TextInteraction(ElementId("tracking-s3-pay-answer")))),
      ExerciseContainer(ElementId("tracking-s3-choose-box"), key("s3ChooseTitle"), List(
        ContentDisplay.text(ElementId("tracking-s3-choose"), key("s3Choose")),
        TextInteraction(ElementId("tracking-s3-choose-answer")))),
      ExerciseContainer(ElementId("tracking-s3-domains-box"), key("s3DomainsTitle"), List(
        LabeledWorkbookElement.term(ElementId("tracking-s3-tracking-box"), key("s3Tracking")),
        ContentDisplay.text(ElementId("tracking-s3-domains-lead"), key("s3DomainsLead")),
        ContentDisplay.text(ElementId("tracking-s3-domains"), key("s3Domains")),
        AnswerTableInteraction(ElementId("tracking-s3-domains-table"), key("s3DomainsTitle"), List(key("domMusiknews"), key("domWerbung24"), key("domLogin"), key("domAnalytics"), key("domVideoplayer")), List(key("belongsDirectly"), key("possiblePurpose")), List(true, false, true, false, false).map(own => List(EditableTableCell.binary(key("yes"), key("no"), Some(own)), EditableTableCell())), Some(key("domain"))))),
      ExerciseContainer(ElementId("tracking-s3-track-box"), key("s3TrackTitle"), List(
        LabeledWorkbookElement.group(ElementId("tracking-s3-parties-box"), key("s3PartiesTitle"), TermLabel, List(
          ContentDisplay.text(ElementId("tracking-s3-parties"), key("s3Parties")),
          ContentDisplay.text(ElementId("tracking-s3-parties-image"), key("s3PartiesImage")))),
        ContentDisplay.text(ElementId("tracking-s3-track-lead"), key("s3TrackLead")),
        ContentDisplay.text(ElementId("tracking-s3-track"), key("s3Track")),
        AnswerTableInteraction(ElementId("tracking-s3-track-table"), key("s3TrackTitle"),
        (1 to 4).map(i => key(s"row$i")), List("youVisit", "embeddedThirdParty", "sentCookie", "thirdPartyRecognises").map(key),
        sites.zipWithIndex.map { (site, index) =>
          List(FixedTableCell(key(site)), FixedTableCell(key("domWerbung24")),
            if index == 0 then FixedTableCell(key("werbeId")) else EditableTableCell(Some(AcceptedAnswer.spellings("werbe_id=58"))), EditableTableCell())
        }, Some(key("step"))))),
      ExerciseContainer(ElementId("tracking-s3-explain-box"), key("s3ExplainTitle"), List(
        ContentDisplay.text(ElementId("tracking-s3-explain"), key("s3Explain")),
        TextInteraction(ElementId("tracking-s3-explain-answer")))),
      ExerciseContainer(ElementId("tracking-s3-args-box"), key("s3ArgsTitle"), List(
        ContentDisplay.text(ElementId("tracking-s3-args"), key("s3Args")),
        AnswerTableInteraction.editable(ElementId("tracking-s3-args-table"), key("s3ArgsTitle"), (1 to 5).map(i => key(s"row$i")), List(key("pro"), key("contra")), Some(key("nr"))))),
      ExerciseContainer(ElementId("tracking-s3-position-box"), key("s3PositionTitle"), List(
        ContentDisplay.text(ElementId("tracking-s3-position"), key("s3Position")),
        TextInteraction(ElementId("tracking-s3-position-answer"))))))
  }

  private def banners = {
    val criteria = List("criterionEasy", "criterionPreselected", "criterionPurposes", "criterionChoice")
    WorkbookSection.titled(ElementId("tracking-s4"), key("s4Title"), List(
      ExerciseContainer(ElementId("tracking-s4-describe-box"), key("s4DescribeTitle"), List(
        LabeledWorkbookElement.group(ElementId("tracking-s4-intro-box"), key("introTitle"), StoryLabel, List(
          ContentDisplay.text(ElementId("tracking-s4-intro"), key("s4Intro")),
          ContentDisplay.text(ElementId("tracking-s4-banner-image"), key("s4BannerImage")),
          ContentDisplay.text(ElementId("tracking-s4-intro-end"), key("s4IntroEnd")))),
        ContentDisplay.text(ElementId("tracking-s4-describe"), key("s4Describe"))) ++ TextInteraction.question(key("s4Describe1"), ElementId("tracking-s4-describe1-answer")) ++ TextInteraction.question(key("s4Describe2"), ElementId("tracking-s4-describe2-answer")) ++ TextInteraction.question(key("s4Describe3"), ElementId("tracking-s4-describe3-answer")) ++ TextInteraction.question(key("s4Describe4"), ElementId("tracking-s4-describe4-answer"))),
      ExerciseContainer(ElementId("tracking-s4-true-false-box"), key("s4TrueFalseTitle"), List(
        ContentDisplay.text(ElementId("tracking-s4-true-false"), key("s4TrueFalse")),
        AssignmentInteraction.scale(ElementId("tracking-s4-true-false-scale"), (1 to 4).map(i => s"s4Statement$i").map(k => WorkbookContent(key(k))), List(WorkbookContent(key("true")), WorkbookContent(key("false"))), Some(List(0, 0, 1, 1))))),
      ExerciseContainer(ElementId("tracking-s4-easier-box"), key("s4EasierTitle"), List(
        ContentDisplay.text(ElementId("tracking-s4-easier"), key("s4Easier")),
        TextInteraction(ElementId("tracking-s4-easier-answer")))),
      ExerciseContainer(ElementId("tracking-s4-necessary-box"), key("s4NecessaryTitle"), List(
        ContentDisplay.text(ElementId("tracking-s4-necessary-lead"), key("s4NecessaryLead")),
        ContentDisplay.text(ElementId("tracking-s4-necessary"), key("s4Necessary")),
        AnswerTableInteraction(ElementId("tracking-s4-necessary-table"), key("s4NecessaryTitle"), List(key("cLogin"), key("cAnalysis"), key("cLanguage"), key("cBasket"), key("cProfile")), List(key("assessment"), key("reason")), List.fill(5)(List(EditableTableCell.choice(List(key("ratherNecessary"), key("ratherNotNecessary"))), EditableTableCell())), Some(key("cookie"))))),
      ExerciseContainer(ElementId("tracking-s4-banners-box"), key("s4BannersTitle"), List(
        LabeledWorkbookElement.term(ElementId("tracking-s4-kinds-box"), key("s4Kinds")),
        ContentDisplay.text(ElementId("tracking-s4-banners-lead"), key("s4BannersLead")),
        ContentDisplay.text(ElementId("tracking-s4-banner-a"), key("s4BannerA")),
        ContentDisplay.text(ElementId("tracking-s4-banner-b"), key("s4BannerB")),
        ContentDisplay.text(ElementId("tracking-s4-banner-c"), key("s4BannerC")),
        ContentDisplay.text(ElementId("tracking-s4-banners"), key("s4Banners")),
        AnswerTableInteraction(ElementId("tracking-s4-banners-table"), key("s4BannersTitle"), criteria.map(key), List(key("bannerA"), key("bannerB"), key("bannerC")), criteria.map(_ => List.fill(3)(EditableTableCell.binary(key("checkMark"), key("crossMark"))))))),
      ExerciseContainer(ElementId("tracking-s4-fair-box"), key("s4FairTitle"), List(ContentDisplay.text(ElementId("tracking-s4-fair"), key("s4Fair"))) ++ TextInteraction.question(key("s4Fairest"), ElementId("tracking-s4-fairest-answer")) ++ TextInteraction.question(key("s4Problematic"), ElementId("tracking-s4-problematic-answer"))),
      ExerciseContainer(ElementId("tracking-s4-requirements-box"), key("s4RequirementsTitle"), List(
        LabeledWorkbookElement.term(ElementId("tracking-s4-gdpr-box"), key("s4Gdpr")),
        ContentDisplay.text(ElementId("tracking-s4-requirements"), key("s4Requirements")),
        AssignmentInteraction.matching(ElementId("tracking-s4-requirements-matching"), None, (1 to 4).map(i => s"s4Req$i").map(k => WorkbookContent(key(k))), List(WorkbookContent(key("informed")), WorkbookContent(key("voluntary")), WorkbookContent(key("active")), WorkbookContent(key("revocable"))), Some(List(1, 0, 2, 3))))),
      ExerciseContainer(ElementId("tracking-s4-court-box"), key("s4CourtTitle"), List(
        ContentDisplay.text(ElementId("tracking-s4-court-lead"), key("s4CourtLead")),
        ContentDisplay.text(ElementId("tracking-s4-court"), key("s4Court")),
        TextInteraction(ElementId("tracking-s4-court-answer")),
        ContentDisplay.text(ElementId("tracking-s4-court-info"), key("s4CourtInfo")))),
      ExerciseContainer(ElementId("tracking-s4-steps-box"), key("s4StepsTitle"), List(
        LabeledWorkbookElement.term(ElementId("tracking-s4-dark-box"), key("s4Dark")),
        ContentDisplay.text(ElementId("tracking-s4-steps"), key("s4Steps")),
        ImageMarksInteraction(ElementId("tracking-s4-step1-marks"), key("s4DarkPattern1"), Some(key("darkPatternHow"))),
        ContentDisplay.text(ElementId("tracking-s4-after-here"), key("s4AfterHere")),
        ImageMarksInteraction(ElementId("tracking-s4-step2-marks"), key("s4DarkPattern2"), Some(key("darkPatternHow"))),
        ContentDisplay.text(ElementId("tracking-s4-after-next"), key("s4AfterNext")),
        ImageMarksInteraction(ElementId("tracking-s4-step3-marks"), key("s4DarkPattern3"), Some(key("darkPatternHow"))))),
      ExerciseContainer(ElementId("tracking-s4-research-box"), key("s4ResearchTitle"), List(ContentDisplay.text(ElementId("tracking-s4-research"), key("s4Research"))) ++ (AnswerTableInteraction(ElementId("tracking-s4-research-table"), key("s4ResearchTitle"), (1 to 5).map(i => key(s"row$i")), List(key("website"), key("darkPatternsUsed"), key("voluntary"), key("active"), key("informed"), key("revocable")), List.fill(5)(List(EditableTableCell(), EditableTableCell()) ++ List.fill(4)(EditableTableCell.binary(key("yes"), key("no")))), Some(key("nr"))) +:
        siteScreenshots.map(site => ContentDisplay.text(ElementId(s"tracking-s4-site-${site.toLowerCase}"), key(s"s4Site$site"))))),
      ExerciseContainer(ElementId("tracking-s4-judge-box"), key("s4JudgeTitle"), List(
        ContentDisplay.text(ElementId("tracking-s4-judge"), key("s4Judge")),
        TextInteraction(ElementId("tracking-s4-judge-answer"))))))
  }

  private def fingerprinting = {
    val both = List(true, true)
    WorkbookSection.titled(ElementId("tracking-s5"), key("s5Title"), List(
      ExerciseContainer(ElementId("tracking-s5-match-box"), key("s5MatchTitle"), List(
        LabeledWorkbookElement.text(ElementId("tracking-s5-intro-box"), key("introTitle"), key("s5Intro"), StoryLabel),
        ContentDisplay.text(ElementId("tracking-s5-visits"), key("s5Visits")),
        ContentDisplay.text(ElementId("tracking-s5-match"), key("s5Match")),
        AnswerTableInteraction(ElementId("tracking-s5-match-table"), key("s5MatchTitle"), (1 to 4).map(i => key(s"row$i")), List(key("visitDay1"), key("reason")), List("D", "C", "A", "B").map(visit => List(EditableTableCell.choice("ABCD".map(v => s"visit$v").map(key), Some(key(s"visit$visit"))),
          EditableTableCell())), Some(key("visitDay2"))))),
      ExerciseContainer(ElementId("tracking-s5-questions-box"), key("s5QuestionsTitle"), List(
        LabeledWorkbookElement.term(ElementId("tracking-s5-frequencies-box"), key("s5Frequencies")),
        ContentDisplay.text(ElementId("tracking-s5-questions"), key("s5Questions")),
        ContentDisplay.text(ElementId("tracking-s5-q1"), key("s5Q1")),
        TextInteraction(ElementId("tracking-s5-q1-answer"), check = Some(TextCheck(AcceptedAnswer.spellings("Chrome")))),
        ContentDisplay.text(ElementId("tracking-s5-q2"), key("s5Q2")),
        TextInteraction(ElementId("tracking-s5-q2-answer"), check = Some(TextCheck(AcceptedAnswer.spellings("375 x 812", "375x812", "375 × 812", "375×812")))),
        ContentDisplay.text(ElementId("tracking-s5-q3"), key("s5Q3")),
        TextInteraction(ElementId("tracking-s5-q3-answer"), check = Some(TextCheck(AcceptedAnswer.spellings("Deutsch", "German", "Tysk")))),
        ContentDisplay.text(ElementId("tracking-s5-q4"), key("s5Q4")),
        TextInteraction(ElementId("tracking-s5-q4-answer")))),
      ExerciseContainer(ElementId("tracking-s5-calc-box"), key("s5CalcTitle"), List(
        ContentDisplay.text(ElementId("tracking-s5-calc"), key("s5Calc")),
        ContentDisplay.text(ElementId("tracking-s5-calc-result"), key("s5CalcResult")),
        NumberInteraction(ElementId("tracking-s5-calc-answer"), NumberMode.Integer, Some(TextCheck(List(Number(1))))))),
      ExerciseContainer(ElementId("tracking-s5-more-box"), key("s5MoreTitle"), List(
        ContentDisplay.text(ElementId("tracking-s5-more"), key("s5More")),
        TextInteraction(ElementId("tracking-s5-more-answer")))),
      ExerciseContainer(ElementId("tracking-s5-gaps-box"), key("s5GapsTitle"), List(
        LabeledWorkbookElement.term(ElementId("tracking-s5-fingerprinting-box"), key("s5Fingerprinting")),
        ContentDisplay.text(ElementId("tracking-s5-gaps"), key("s5Gaps")),
        gaps(ElementId("tracking-s5-gaps-matching"), fingerprintWords, List("wordFeatures", "wordFingerprint", "wordCompared", "wordRecognise")))),
      ExerciseContainer(ElementId("tracking-s5-cross-box"), key("s5CrossTitle"), List(
        ContentDisplay.text(ElementId("tracking-s5-cross"), key("s5Cross")),
        AnswerTableInteraction(ElementId("tracking-s5-cross-table"), key("s5CrossTitle"), (1 to 6).map(i => s"s5Cross$i").map(key), List(key("cookies"), key("fingerprinting")), List(List(true, false), both, List(false, true), both, List(true, false), List(false, true))
          .map(_.map(applies => EditableTableCell.binary(key("checkMark"), key("crossMark"), Some(applies)))), Some(key("statement"))))),
      ExerciseContainer(ElementId("tracking-s5-compare-box"), key("s5CompareTitle"), List(
        ContentDisplay.text(ElementId("tracking-s5-compare"), key("s5Compare")),
        AnswerTableInteraction.editable(ElementId("tracking-s5-compare-table"), key("s5CompareTitle"), List(key("basicIdea"), key("storageLocation"), key("visibility"), key("deletability"), key("controllability")), List(key("cookies"), key("fingerprinting")), Some(key("category"))))),
      ExerciseContainer(ElementId("tracking-s5-friend-box"), key("s5FriendTitle"), List(
        ContentDisplay.text(ElementId("tracking-s5-friend-lead"), key("s5FriendLead")),
        ContentDisplay.text(ElementId("tracking-s5-friend"), key("s5Friend")),
        TextInteraction(ElementId("tracking-s5-friend-answer"))))))
  }

  private def protection = {
    def measure(i: Int) = LabeledWorkbookElement.text(ElementId(s"tracking-s6-measure$i-box"), key(s"measure${i}Title"), key(s"measure$i"), TermLabel)
    def person(name: String, text: String) = LabeledWorkbookElement.text(ElementId(s"tracking-s6-$name-box"), key(name), key(text), StoryLabel)
    val measures = List("rateBanner", "rateDelete", "ratePrivate", "rateOnClose", "rateBlock")
    WorkbookSection.titled(ElementId("tracking-s6"), key("s6Title"), List(
      ExerciseContainer(ElementId("tracking-s6-persons-box"), key("s6PersonsTitle"), List(
        ContentDisplay.text(ElementId("tracking-s6-lead"), key("s6Lead")),
        person("mira", "s6Mira"),
        person("lio", "s6Lio"),
        person("han", "s6Han"))),
      ExerciseContainer(ElementId("tracking-s6-behaviour-box"), key("s6BehaviourTitle"), List(
        ContentDisplay.text(ElementId("tracking-s6-behaviour"), key("s6Behaviour")),
        TextInteraction(ElementId("tracking-s6-behaviour-answer")))),
      ExerciseContainer(ElementId("tracking-s6-game-box"), key("s6GameTitle"), List(
        measure(1),
        ContentDisplay.text(ElementId("tracking-s6-game"), key("s6Game")))),
      ExerciseContainer(ElementId("tracking-s6-disadvantage-box"), key("s6DisadvantageTitle"), List(
        ContentDisplay.text(ElementId("tracking-s6-disadvantage"), key("s6Disadvantage")),
        TextInteraction(ElementId("tracking-s6-disadvantage-answer")))),
      ExerciseContainer(ElementId("tracking-s6-delete-box"), key("s6DeleteTitle"), List(
        measure(2),
        ContentDisplay.text(ElementId("tracking-s6-delete"), key("s6Delete")),
        ContentDisplay.text(ElementId("tracking-s6-delete-image"), key("s6DeleteImage")))),
      ExerciseContainer(ElementId("tracking-s6-compare12-box"), key("s6Compare12Title"), List(
        ContentDisplay.text(ElementId("tracking-s6-compare12"), key("s6Compare12")),
        TextInteraction(ElementId("tracking-s6-compare12-answer")))),
      ExerciseContainer(ElementId("tracking-s6-compare23-box"), key("s6Compare23Title"), List(
        measure(3),
        ContentDisplay.text(ElementId("tracking-s6-compare23"), key("s6Compare23")),
        TextInteraction(ElementId("tracking-s6-compare23-answer")))),
      ExerciseContainer(ElementId("tracking-s6-setting-box"), key("s6SettingTitle"), List(
        ContentDisplay.text(ElementId("tracking-s6-setting"), key("s6Setting")),
        ContentDisplay.text(ElementId("tracking-s6-setting-image"), key("s6SettingImage")))),
      ExerciseContainer(ElementId("tracking-s6-questions-box"), key("s6QuestionsTitle"), List(
        measure(4),
        ContentDisplay.text(ElementId("tracking-s6-questions"), key("s6Questions"))) ++ TextInteraction.question(key("s6Q1"), ElementId("tracking-s6-q1-answer")) ++ TextInteraction.question(key("s6Q2"), ElementId("tracking-s6-q2-answer"))),
      ExerciseContainer(ElementId("tracking-s6-check-box"), key("s6CheckTitle"), List(
        ContentDisplay.text(ElementId("tracking-s6-check"), key("s6Check")),
        TextInteraction(ElementId("tracking-s6-check-answer")))),
      ExerciseContainer(ElementId("tracking-s6-rate-box"), key("s6RateTitle"), List(
        ContentDisplay.text(ElementId("tracking-s6-rate"), key("s6Rate")),
        AnswerTableInteraction(ElementId("tracking-s6-rate-table"), key("s6RateTitle"), measures.map(key), List(key("effectiveness"), key("effort"), key("suitability")), measures.map(_ => List.fill(3)(rating)), Some(key("measure"))))),
      ExerciseContainer(ElementId("tracking-s6-recommend-box"), key("s6RecommendTitle"), List(
        ContentDisplay.text(ElementId("tracking-s6-recommend"), key("s6Recommend")),
        TextInteraction(ElementId("tracking-s6-recommend-answer")))),
      ExerciseContainer(ElementId("tracking-s6-plan-box"), key("s6PlanTitle"), List(
        ContentDisplay.text(ElementId("tracking-s6-plan"), key("s6Plan")),
        TextInteraction(ElementId("tracking-s6-plan-answer")))),
      ExerciseContainer.text(ElementId("tracking-s6-extra"), key("s6ExtraTitle"), key("s6Extra")),
      ExerciseContainer(ElementId("tracking-s6-terms-box"), key("s6TermsTitle"), List(
        ContentDisplay.text(ElementId("tracking-s6-terms"), key("s6Terms")),
        AssignmentInteraction.matching(ElementId("tracking-s6-terms-matching"), None, (1 to 4).map(i => s"s6Way$i").map(k => WorkbookContent(key(k))), List(WorkbookContent(key("standardisation")), WorkbookContent(key("randomisation")), WorkbookContent(key("standardBrowser")), WorkbookContent(key("reduction"))), Some(List(3, 0, 2, 1))))),
      ExerciseContainer(ElementId("tracking-s6-disadvantages-box"), key("s6DisadvantagesTitle"), List(
        LabeledWorkbookElement.term(ElementId("tracking-s6-perfect-box"), key("s6Perfect")),
        ContentDisplay.text(ElementId("tracking-s6-disadvantages"), key("s6Disadvantages")),
        AssignmentInteraction.scale(ElementId("tracking-s6-disadvantages-scale"), (1 to 4).map(i => s"s6Con$i").map(k => WorkbookContent(key(k))), List(WorkbookContent(key("reduction")), WorkbookContent(key("standardisation")), WorkbookContent(key("randomisation"))), Some(List(1, 2, 1, 0))))),
      ExerciseContainer(ElementId("tracking-s6-test-box"), key("s6TestTitle"), List(
        ContentDisplay.text(ElementId("tracking-s6-test"), key("s6Test")),
        TextInteraction(ElementId("tracking-s6-test-answer")))),
      ExerciseContainer(ElementId("tracking-s6-choose-box"), key("s6ChooseTitle"), List(
        ContentDisplay.text(ElementId("tracking-s6-choose"), key("s6Choose")),
        TextInteraction(ElementId("tracking-s6-choose-answer")))),
      ExerciseContainer(ElementId("tracking-s6-do-box"), key("s6DoTitle"), List(
        ContentDisplay.text(ElementId("tracking-s6-do"), key("s6Do")),
        TextInteraction(ElementId("tracking-s6-do-answer"))))))
  }

  private def reflection = {
    WorkbookSection.titled(ElementId("tracking-s7"), key("s7Title"), List(
      ExerciseContainer(ElementId("tracking-s7-reflect-box"), key("s7ReflectTitle"), List(ContentDisplay.text(ElementId("tracking-s7-reflect"), key("s7Reflect"))) ++ TextInteraction.question(key("s7Q1"), ElementId("tracking-s7-q1-answer")) ++ TextInteraction.question(key("s7Q2"), ElementId("tracking-s7-q2-answer")) ++ TextInteraction.question(key("s7Q3"), ElementId("tracking-s7-q3-answer")) ++ TextInteraction.question(key("s7Q4"), ElementId("tracking-s7-q4-answer")))))
  }

  private def glossary = WorkbookSection.titled(ElementId("tracking-glossary"), key("glossaryTitle"),
    List(ExerciseContainer.text(ElementId("tracking-glossary-terms"), key("glossaryTitle"), key("glossary"))))
}

object CreateTrackingWorkbook {
  private val profileCategories = List("interests", "purchases", "situation", "ageGroup", "residence", "problems")

  private val cookieWords = List("wordBrowser", "wordCookie", "wordSends", "wordSession", "wordStorage", "wordStores")

  private val fingerprintWords = List("wordFingerprint", "wordFeatures", "wordCompared", "wordRecognise")

  private val siteScreenshots =
    List("Wetter", "Google", "Dm", "Stw1", "Stw2", "Jmw", "Amazon", "Rki")
}
