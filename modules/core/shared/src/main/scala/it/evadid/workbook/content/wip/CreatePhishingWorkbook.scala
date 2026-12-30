package it.evadid.workbook.content.wip

import it.evadid.core.datastructures.language.AppLanguage.{Danish, English, German}
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookId}
import it.evadid.workbook.abstractions.grading.AcceptedAnswer
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.display.{ColumnPanel, MailSortingSolution}
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{HintLabel, LabelType, SafetyLabel, StoryLabel, TeacherLabel, TermLabel}
import it.evadid.workbook.elements.structure.{ExerciseGroup, Workbook, WorkbookSection}
import it.evadid.workbook.interactions.assignment.{AssignmentInteraction, AssignmentItem, AssignmentLayout}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.basic.TextInteraction.TextCheck
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import it.evadid.workbook.interactions.table.*
import it.evadid.workbook.interactions.text.{UnicodeComparisonAnswer, UnicodeComparisonInteraction, UnicodeText}
import it.evadid.workbook.session.user.{User, UserId}

/** Marvin Kretschmer's phishing workbook: the teacher's opening slide with the mail simulator, the six sections of
  * `WorkbookPhishing.pdf` and its ten modules, word for word in the language map `phishingWorkbook`. The modules follow
  * section 4, which asks learners to choose some of them. Every box of the original is a box here: an information
  * box keeps its title, a task box is titled by the task's first sentence, and the text leading to a box opens it.
  * Element IDs are `phishing-<scope>-<name>`, the scope naming the section or module (`s1`, `w3`, `t2`, …), boxes ending
  * in `-box`. The mailbox of section 0 and the converter keep their established IDs outside this scheme, so
  * that saved answers stay with their exercise. What differs from the original:
  * [phishing workbook](docs/lookandfeel/workbooks/phishing.md).
  */
case class CreatePhishingWorkbook() extends WorkbookFactory {
  import CreatePhishingWorkbook.*

  override val workbookId: WorkbookId = WorkbookId("workbookPhishing")

  override val languages: LanguageConfig = LanguageConfig(List(German, English, Danish), Some(German))

  /** `phishing-<scope>-<name>`, without repeating the scope that most keys start with. */
  private def eid(scope: String, name: String) =
    ElementId(s"phishing-$scope-${nameFromKey(name).stripPrefix(s"$scope-")}")

  private def text(scope: String, key: String): WorkbookElement = contentDisplay(eid(scope, key), group + "/" + key)

  private def box(scope: String, name: String, title: String, elements: WorkbookElement*): WorkbookElement =
    container(eid(scope, s"$name-box"), group + "/" + title, elements)

  /** An information box of the original: the text `key` under the heading `title`, coloured by `label`. */
  private def info(scope: String, name: String, title: String, key: String, label: LabelType = TermLabel): WorkbookElement =
    labeledInstruction(eid(scope, s"$name-box"), group + "/" + title, group + "/" + key, label)

  /** A box of several parts, e.g. an information box whose text has pictures, tables or columns between its parts:
    * `parts` in order under `title`, coloured by `label`.
    */
  private def infoOf(scope: String, name: String, title: String, label: LabelType, parts: WorkbookElement*): WorkbookElement =
    labeledGroup(eid(scope, s"$name-box"), group + "/" + title, parts, label)

  /** The entries `keys` side by side. */
  private def columns(scope: String, name: String, keys: String*): WorkbookElement =
    ColumnPanel(eid(scope, name), keys.map(text(scope, _)))

  private def scenario(scope: String, key: String): WorkbookElement = info(scope, "scenario", "scenario", key, StoryLabel)

  /** A box titled by `<name>Title`, showing `lead` keys before and the task text `<name>` (where the original has
    * more than one sentence) after the title. */
  private def task(scope: String, name: String, lead: Seq[String], hasText: Boolean, elements: WorkbookElement*): WorkbookElement =
    box(scope, name, s"${name}Title", (lead.map(text(scope, _)) ++ Option.when(hasText)(text(scope, name)) ++ elements)*)

  private def answer(scope: String, name: String, check: Option[TextCheck] = None): WorkbookElement =
    TextInteraction(eid(scope, s"$name-answer"), check)

  /** A task answered in free text. */
  private def written(scope: String, name: String, lead: String*): WorkbookElement =
    task(scope, name, lead, hasText = false, answer(scope, name))

  private def writtenWithText(scope: String, name: String, lead: String*): WorkbookElement =
    task(scope, name, lead, hasText = true, answer(scope, name))

  /** The closing box of a module: how it helped to recognize phishing. */
  private def measure(scope: String): WorkbookElement =
    box(scope, "measure", "measure", text(scope, "measureTask"), answer(scope, "measure"))

  private def mailLead(scope: String, image: String): Seq[WorkbookElement] = List(text(scope, "mailLead"), text(scope, image))

  /** A table captioned by its box's title; without `rowHeader`, the row labels' column has the default heading. */
  private def table(scope: String, name: String, rowHeader: Option[String], rows: Seq[String], columns: Seq[String],
      cells: Seq[Seq[AnswerTableCell]] = Nil): AnswerTableInteraction =
    AnswerTableInteraction(eid(scope, s"$name-table"), id(s"${name}Title"), rows.map(id), columns.map(id),
      if cells.isEmpty then rows.map(_ => columns.map(_ => EditableTableCell())) else cells, rowHeader.map(id))

  /** Each statement rated on the same categories, graded where `expected` is given. */
  private def scale(scope: String, name: String, statements: Seq[String], categories: Seq[String],
      expected: Option[Seq[Int]]): AssignmentInteraction =
    AssignmentInteraction(eid(scope, s"$name-scale"), None, statements.map(key => AssignmentItem(WorkbookContent(id(key)))),
      categories.map(key => WorkbookContent(id(key))), expected, layout = AssignmentLayout.Scale)

  private def mailbox(scope: String, name: String, mailboxId: ElementId, lead: String*): WorkbookElement =
    box(scope, name, "mailboxAgainTitle", (lead.map(text(scope, _)) ++ List(text(scope, "mailboxSteps"),
      PhishingMailboxData.mailbox(mailboxId), text(scope, "mailboxCount"), answer(scope, s"$name-count")))*)

  override def createWorkbook: Workbook = workbook(group + "/title", List(start, whatIsPhishing, dangers, whyItWorks,
    methods, lookAndFeel, displayName, hiddenUrls, domainSpoofing, network, unicodeSpoofing, psychology, spearPhishing,
    malware, espionage, unmasking, checklist), User("Marvin Kretschmer", UserId("author-phishing-marvin-kretschmer"), ""))

  private def section(name: String, elements: WorkbookElement*): WorkbookSection =
    section(ElementId(s"phishing-${nameFromKey(name)}"), group + "/" + s"${name}Title", elements)

  /** The sorting exercise at the start, whose solution the teacher box shows. */
  private val mailbox = ElementId("phishing-original-mailbox")

  private def start = {
    val s = "start"
    section(s, text(s, "subtitle"), scenario(s, "startScenario"),
      box(s, "task", "startTaskTitle", text(s, "mailboxSteps"), PhishingMailboxData.mailbox(mailbox),
        infoOf(s, "teacher", "teacherTitle", TeacherLabel,
          text(s, "teacherNotes"), text(s, "teacherSolution"), MailSortingSolution(eid(s, "teacher-sorting"), mailbox))))
  }

  private def whatIsPhishing = {
    val s = "s1"
    section(s,
      task(s, "s1Count", List("s1Intro"), hasText = false, answer(s, "s1Count")),
      info(s, "what", "s1WhatBox", "s1What"), text(s, "s1ExampleLead"), text(s, "exampleMail"), text(s, "exampleWebsite"),
      task(s, "s1TrueFalse", Nil, hasText = false,
        scale(s, "s1TrueFalse", (1 to 5).map(i => s"s1Statement$i"), List("true", "false"), Some(List(1, 1, 0, 0, 1)))),
      text(s, "s1ProcessLead"), info(s, "process", "s1ProcessBox", "s1Process"),
      task(s, "s1Order", List("s1OrderLead"), hasText = false,
        ReorderInteraction.texts(eid(s, "s1Order-reorder"), (1 to 5).map(i => id(s"s1Step$i")), seed = 3)),
      task(s, "s1Features", List("s1FeaturesLead"), hasText = true,
        table(s, "s1Features", Some("nr"), numbers(3), List("s1OwnFeature"))),
      task(s, "s1Subjects", Nil, hasText = false, table(s, "s1Subjects", Some("nr"), numbers(3), List("s1Subject"))),
      text(s, "s1SimpleFeaturesLead"), info(s, "simple-features", "s1SimpleFeaturesBox", "s1SimpleFeatures"),
      task(s, "s1Match", Nil, hasText = false, text(s, "s1MatchMail"),
        AssignmentInteraction.matching(eid(s, "s1Match-matching"), None, features.map(key => WorkbookContent(id(key))),
          (1 to 6).map(i => WorkbookContent(id(s"box$i"))), Some(featureBoxes))),
      mailbox(s, "s1Again", ElementId("phishing-s1-mailbox"), "s1AgainLead"),
      info(s, "outlook", "s1WhatBox", "s1Outlook"))
  }

  private def dangers = {
    val s = "s2"
    section(s,
      scenario(s, "s2Julian"),
      writtenWithText(s, "s2Perspective"),
      info(s, "danger", "s2DangerBox", "s2Danger"),
      writtenWithText(s, "s2Crimes"),
      info(s, "credentials", "s2CredentialsBox", "s2Credentials"),
      task(s, "s2Methods", Nil, hasText = false,
        scale(s, "s2Methods", List("s2Password", "s2Fingerprint", "s2AppConfirmation", "s2CardPin", "s2CardAtm"),
          List("knowledge", "ownership", "inherence"), Some(List(0, 2, 1, 0, 1))), text(s, "s2AppFootnote")),
      task(s, "s2MoreMethods", Nil, hasText = true,
        table(s, "s2MoreMethods", None, List("s2Method1", "s2Method2"), List("s2Method", "s2CredentialType"))),
      task(s, "s2Phishable", Nil, hasText = true,
        table(s, "s2Phishable", Some("s2Credential"), List("s2Password", "s2BankCard", "s2App", "s2CardPin"), List("s2Obtainable", "s2Why"),
          List.fill(4)(List(yesNo(), EditableTableCell())))),
      task(s, "s2Compare", Nil, hasText = true, table(s, "s2Compare", Some("credentialKind"), List("knowledge", "ownership"), List("explanation"))),
      task(s, "s2Reuse", Nil, hasText = true, table(s, "s2Reuse", Some("credentialKind"), List("knowledge", "ownership"), List("explanation"))),
      writtenWithText(s, "s2TwoFactor"),
      written(s, "s2TwoFactorSafety"),
      written(s, "s2TwoFactorSetup"))
  }

  private def whyItWorks = {
    val s = "s3"
    section(s,
      written(s, "s3Guess", "s3Lead"),
      info(s, "social", "s3SocialBox", "s3Social"),
      writtenWithText(s, "s3Goal"),
      task(s, "s3Attacks", Nil, hasText = false,
        scale(s, "s3Attacks", (1 to 4).map(i => s"s3Attack$i"), List("yes", "no"), Some(List(0, 1, 1, 0)))),
      writtenWithText(s, "s3Special"),
      info(s, "hint", "s3HintBox", "s3Hint", HintLabel),
      writtenWithText(s, "s3Definition", "s3DefinitionLead"),
      text(s, "s3MatsLead"), scenario(s, "s3Mats"),
      writtenWithText(s, "s3Answer"))
  }

  private def methods = {
    val s = "s4"
    def done(key: String) = checklist(eid(s, s"done-$key"), group + "/" + key)
    section(s, task(s, "s4Modules", List("s4Lead"), hasText = true,
      text(s, "s4Warnings"), done("s4LookFeel"), done("s4Sender"), done("s4HiddenLinks"), done("s4Spoofing1"),
      text(s, "s4Technical"), done("s4Network"), done("s4Spoofing2"),
      text(s, "s4Deepening"), done("s4Psychology"), done("s4Spear"), done("s4Malware"), done("s4Politics"),
      text(s, "s4Footnote")))
  }

  private def lookAndFeel = {
    val s = "w1"
    section(s,
      task(s, "w1Real", Nil, hasText = false, (mailLead(s, "w1Mail") :+ answer(s, "w1Real"))*),
      info(s, "explanation", "w1Box", "w1Explanation"),
      written(s, "w1How"), written(s, "w1Goal"), written(s, "w1Unforgeable"),
      measure(s))
  }

  private def displayName = {
    val s = "w2"
    section(s,
      task(s, "w2Grandpa", Nil, hasText = false, (mailLead(s, "w2Mail") ++ List(text(s, "w2Grandpa"), answer(s, "w2Grandpa")))*),
      infoOf(s, "explanation", "w2Box", TermLabel, text(s, "w2Explanation"),
        columns(s, "w2Images", "w2ImageWithAddress", "w2ImageWithoutAddress"), text(s, "w2ExplanationEnd")),
      writtenWithText(s, "w2Why"),
      task(s, "w2Try", List("w2TryLead"), hasText = true),
      writtenWithText(s, "w2Experience"),
      measure(s))
  }

  private def hiddenUrls = {
    val s = "w3"
    section(s,
      task(s, "w3Feature", Nil, hasText = false, (mailLead(s, "w3Mail") ++ List(text(s, "w3Lead"), text(s, "w3Feature"),
        answer(s, "w3Feature")))*),
      info(s, "links", "w3LinksBox", "w3Links"),
      infoOf(s, "hidden", "w3HiddenBox", TermLabel, text(s, "w3Hidden"), columns(s, "w3Examples", "w3ExampleButton", "w3ExampleQrCode")),
      task(s, "w3Find", Nil, hasText = false,
        ColumnPanel(eid(s, "w3Find-mails"), PhishingMailboxData.linkMails.zipWithIndex.map((mail, index) =>
          ExerciseGroup(eid(s, s"w3Find-mail-${index + 1}"), List(text(s, s"w3FindMail${index + 1}"),
            PhishingMailboxData.preview(eid(s, s"w3Find-mail-${index + 1}-preview"), mail))))),
        table(s, "w3Find", Some("w3Anchors"), List("w3ClickHere", "w3Discount", "w3Google"), List("w3HiddenUrl"),
          PhishingMailboxData.linkTargets.map(url => List(EditableTableCell(Some(AcceptedAnswer.spellings(urlSpellings(url)*))))))),
      written(s, "w3Goal"),
      measure(s))
  }

  /** The beginning shared by "Warnzeichen 4" and its extended version "Technische Aspekte 2"; learners do only one. */
  private def spoofingBasics(s: String): Seq[WorkbookElement] = List(
    task(s, "spoofSuspicious", Nil, hasText = false, (mailLead(s, "klarnaMail") ++ List(text(s, "spoofSuspicious"),
      answer(s, "spoofSuspicious")))*),
    text(s, "domainsLead"), infoOf(s, "domains", "domainsBox", TermLabel, text(s, "domains"), text(s, "domainsUrlImage"),
      text(s, "domainsParts"), text(s, "domainsEnd")),
    task(s, "mainAddress", Nil, hasText = false, table(s, "mainAddress", Some("website"), List("urlPlanetarium", "urlDfb", "urlSparkasse"),
      List("mainAddress"), List("planetarium.berlin", "fanshop.io", "suport.ru").map(domain => List(EditableTableCell(Some(AcceptedAnswer.spellings(domain))))))),
    task(s, "klarnaResearch", Nil, hasText = true, answer(s, "klarnaResearch", Some(TextCheck(AcceptedAnswer.spellings(urlSpellings("klarna.com")*))))),
    written(s, "klarnaDifference"),
    info(s, "spoofing", "spoofingBox", "spoofing"),
    task(s, "trust", Nil, hasText = true, table(s, "trust", Some("emailOrUrl"),
      List("addrGoogle", "addrApple", "addrYoutube", "addrPaypal", "addrInstagram"), List("trustYesNo", "original"),
      imitated.map(original => List(yesNo(Some(original.isEmpty)), EditableTableCell(Option.when(original.nonEmpty)(AcceptedAnswer.spellings(original*))))))),
    writtenWithText(s, "spoofWhy"))

  private def domainSpoofing = {
    val s = "w4"
    section(s, (spoofingBasics(s) :+ measure(s))*)
  }

  private def unicodeSpoofing = {
    val s = "t2"
    section(s, (spoofingBasics(s) ++ List(
      writtenWithText(s, "t2Lookalike", "t2LookalikeLead"),
      text(s, "t2CharactersLead"), infoOf(s, "characters", "t2CharactersBox", TermLabel, text(s, "t2Characters"),
        text(s, "t2CharactersCaption"), columns(s, "t2CharactersTables", "t2CharactersTable1", "t2CharactersTable2", "t2CharactersTable3")),
      writtenWithText(s, "t2Name"),
      task(s, "t2Decode", List("t2DecodeLead"), hasText = true, answer(s, "t2Decode", Some(TextCheck(AcceptedAnswer.spellings("Passwort", "PASSWORT"))))),
      info(s, "unicode", "t2UnicodeBox", "t2Unicode"),
      task(s, "t2Sentence", List("t2ConverterLead"), hasText = true, answer(s, "t2Sentence", Some(TextCheck(AcceptedAnswer.spellings(codePointSpellings(unicodeSentence)*))))),
      task(s, "t2Compare", List("t2CompareLead"), hasText = true,
        UnicodeComparisonInteraction(ElementId("phishing-unicode"), id("t2Converter"), UnicodeComparisonAnswer("goοɡle.com", "google.com")),
        answer(s, "t2Compare")),
      writtenWithText(s, "t2Relate"),
      info(s, "homograph", "t2HomographBox", "t2Homograph"),
      writtenWithText(s, "t2Statement"),
      task(s, "t2UrlTrust", Nil, hasText = true, table(s, "t2UrlTrust", Some("urls"),
        List("urlPaypalCyrillic", "urlGoogle", "urlAmazon", "urlEbayCyrillic"), List("trustYesNo", "reason"),
        List(false, true, false, false).map(trusted => List(yesNo(Some(trusted)), EditableTableCell())))),
      measure(s)))*)
  }

  private def network = {
    val s = "t1"
    section(s,
      task(s, "t1Open", List("t1Lead"), hasText = true, text(s, "t1QrCode"), answer(s, "t1Open")),
      text(s, "t1HttpLead"), info(s, "http", "t1HttpBox", "t1Http"),
      writtenWithText(s, "t1Exchange"),
      writtenWithText(s, "t1Valuable"),
      info(s, "mitm", "t1MitmBox", "t1Mitm"),
      written(s, "t1Insecure"),
      info(s, "https", "t1HttpsBox", "t1Https"),
      task(s, "t1Encrypted", Nil, hasText = false, text(s, "t1AddressBar3"), text(s, "t1AddressBar4"),
        scale(s, "t1Encrypted", List("t1UrlTelekon", "t1UrlDuden", "t1Url3", "t1Url4"), List("t1Encrypted", "t1NotEncrypted"),
          Some(List(1, 0, 0, 1)))),
      written(s, "t1Safer"),
      text(s, "t1CertificatesLead"), info(s, "certificates", "t1CertificatesBox", "t1Certificates"),
      task(s, "t1Paypal", Nil, hasText = true, table(s, "t1Paypal", None,
        List("t1DomainName", "t1Owner", "t1ValidUntil", "t1Authority", "t1MoreInfo"), List("t1Certificate"))),
      text(s, "t1RomyLead"), scenario(s, "t1Romy"), text(s, "t1RomyWebsite"), text(s, "t1RomyCertificate"),
      writtenWithText(s, "t1RomyTrust"),
      writtenWithText(s, "t1Youtube", "t1YoutubeLead"),
      info(s, "san", "t1SanBox", "t1San"),
      writtenWithText(s, "t1SanGuess"),
      task(s, "t1SanCheck", Nil, hasText = true, table(s, "t1SanCheck", Some("domain"),
        List("t1Kids", "t1Adults", "t1Messenger", "t1PaypalPay"), List("mainDomain", "trustShort", "reason"),
        List(FixedTableCell(id("t1KidsDomain")), FixedTableCell(id("t1KidsTrust")), FixedTableCell(id("t1KidsReason"))) ::
          List.fill(3)(List(EditableTableCell(), yesNo(), EditableTableCell())))),
      info(s, "caution", "t1CautionBox", "t1Caution", SafetyLabel),
      measure(s))
  }

  private def psychology = {
    val s = "v1"
    section(s,
      task(s, "v1Notice", Nil, hasText = false, (mailLead(s, "v1Mail") :+ answer(s, "v1Notice"))*),
      written(s, "v1Method", "v1MethodLead"),
      writtenWithText(s, "v1Scenarios", "v1ScenariosLead"),
      info(s, "levers", "v1LeversBox", "v1Levers"),
      task(s, "v1Analyse", Nil, hasText = true, table(s, "v1Analyse", Some("v1Message"),
        List("v1Message1", "v1Message2", "v1Message3"), List("v1Lever", "explanation"))),
      written(s, "v1Pause"),
      task(s, "v1Own", Nil, hasText = true, PhishingMailboxData.practiceMailbox(eid(s, "v1Own-mailbox")), text(s, "v1OwnLevers"),
        answer(s, "v1Own")),
      measure(s))
  }

  private def spearPhishing = {
    val s = "v2"
    section(s,
      task(s, "v2Address", Nil, hasText = false, (mailLead(s, "tournamentMail") :+ answer(s, "v2Address"))*),
      info(s, "spear", "v2SpearBox", "v2Spear"),
      writtenWithText(s, "v2Known"),
      task(s, "v2Compare", Nil, hasText = true, table(s, "v2Compare", Some("nr"), List("row1Dot", "row2Dot", "row3Dot"),
        List("v2Feature", "v2Classic", "v2SpearColumn"))),
      info(s, "company", "v2CompanyBox", "v2Company"),
      written(s, "v2Danger"),
      task(s, "v2Classic", Nil, hasText = false, text(s, "v2ClassicTask"), answer(s, "v2Classic")),
      measure(s))
  }

  private def malware = {
    val s = "v3"
    section(s,
      task(s, "v3Request", Nil, hasText = false, (mailLead(s, "tournamentMail") :+ answer(s, "v3Request"))*),
      written(s, "v3Deviation"),
      text(s, "v3MalwareLead"), info(s, "malware", "v3MalwareBox", "v3Malware"),
      task(s, "v3Risk", Nil, hasText = true, table(s, "v3Risk", Some("v3FileName"),
        List("v3FileJpg", "v3FileExe", "v3FileZip", "v3FileDocx", "v3FileDocm", "v3FilePdf"), List("v3Risky", "v3HowToTell"),
        List(false, true, true, false, true, false).map(risky =>
          List(EditableTableCell.choice(List(id("checkMark"), id("crossMark")), Some(id(if risky then "checkMark" else "crossMark"))), EditableTableCell())))),
      task(s, "v3Types", Nil, hasText = true, AnswerTableInteraction(eid(s, "malware-types"), id("v3TypesTitle"),
        List("v3Jamal", "v3Frida", "v3Chris").map(id), List(id("v3MalwareType")),
        List("adware", "ransomware", "spyware").map(kind => List(EditableTableCell.choice(malwareKinds, Some(id(kind))))),
        Some(id("v3Observation")))),
      writtenWithText(s, "v3Difference"),
      written(s, "v3Visit"),
      measure(s))
  }

  private def espionage = {
    val s = "v4"
    section(s,
      task(s, "v4Research", List("v4Lead", "v4Tagesschau", "v4Zeit", "v4Taz"), hasText = true, answer(s, "v4Research")),
      task(s, "v4Properties", List("v4BsiLead"), hasText = false, text(s, "v4BsiMessage1"), text(s, "v4BsiMessage2"),
        text(s, "v4BsiSource"), table(s, "v4Properties", Some("v1Message"), List("v4Message1", "v4Message2"), List("row1Dot", "row2Dot", "row3Dot"))),
      written(s, "v4Politician", "v4DebateLead", "v4Lindholz", "v4Quote"),
      task(s, "v4Discuss", Nil, hasText = false, table(s, "v4Discuss", Some("nr"), numbers(3), List("v4Pro", "v4Contra")),
        text(s, "v4DiscussHint")),
      written(s, "v4Position"))
  }

  private def unmasking = {
    val s = "s5"
    section(s,
      mailbox(s, "s5Again", ElementId("phishing-s5-mailbox"), "s5Lead"),
      task(s, "s5Compare", Nil, hasText = true, table(s, "s5Compare", None, List("s5Correct"),
        List("s5Attempt1", "s5Attempt2", "s5Attempt3")), answer(s, "s5Compare")),
      writtenWithText(s, "s5Revisit"),
      info(s, "caution", "s5CautionBox", "s5Caution", SafetyLabel),
      text(s, "s5ContactLead"), info(s, "contact", "s5ContactBox", "s5Contact"),
      written(s, "s5Actions"),
      written(s, "s5Strategy"))
  }

  private def checklist = {
    val s = "s6"
    section(s,
      scenario(s, "s6Grandma"), text(s, "s6GrandmaMail"),
      written(s, "s6Features"),
      writtenWithText(s, "s6Reactions"),
      written(s, "s6Ignorance", "s6IgnoranceLead"),
      task(s, "s6Flyer", List("s6Knowledge"), hasText = true),
      box(s, "template", "s6TemplateTitle",
        text(s, "s6Careful"), answer(s, "s6Careful"),
        text(s, "s6Check"), table(s, "s6Check", Some("nr"), numbers(5), List("s6Measure", "s6Description", "s6Reason")),
        text(s, "s6Unsure"), answer(s, "s6Unsure")))
  }
}

object CreatePhishingWorkbook {
  val group = "phishingWorkbook"

  private def id(key: String) = LanguageMapContentId(s"$group/$key")

  private def numbers(count: Int): Seq[String] = (1 to count).map(i => s"row$i")

  private def yesNo(expected: Option[Boolean] = None): EditableTableCell =
    EditableTableCell.choice(List(id("yes"), id("no")), expected.map(yes => id(if yes then "yes" else "no")))


  /** `domain` (with an optional path) as a learner may copy it from the browser: with or without protocol, `www.` and
    * a closing slash. */
  private def urlSpellings(domain: String): Seq[String] = for {
    protocol <- List("", "http://", "https://")
    www <- List("", "www.")
    slash <- List("", "/")
  } yield protocol + www + domain + slash

  /** Per address of the trust table (`addrGoogle` … `addrInstagram`), the spellings of the original it imitates; empty
    * where the address is genuine. */
  private val imitated: Seq[Seq[String]] = List(
    urlSpellings("google.com") ++ List("info@google.com", "Google"), Nil, urlSpellings("youtube.com") ++ List("YouTube", "Youtube"), Nil,
    urlSpellings("instagram.com") ++ List("Instagram"))

  /** The sentence of `t2Sentence`, the same in every language. */
  private val unicodeSentence: String = "Nein heißt Нет"

  /** `text` as the numbers of its characters, decimal or as the converter shows them (`U+004E`), separated by spaces or
    * commas. */
  private def codePointSpellings(text: String): Seq[String] = {
    val characters = UnicodeText.characters(text)
    for {
      numbers <- List(characters.map(_.codePoint.toString), characters.map(_.hexadecimal))
      separator <- List(" ", ", ", ",")
    } yield numbers.mkString(separator)
  }

  private val malwareKinds = List("adware", "keylogger", "spyware", "ransomware").map(id)

  /** The features to match in the e-mail picture, and the box each points to. */
  private val features = List("featureImpersonal", "featureSender", "featureLinks", "featureData", "featurePressure", "featureSpelling")
  private val featureBoxes = List(1, 0, 3, 5, 4, 2)
}
