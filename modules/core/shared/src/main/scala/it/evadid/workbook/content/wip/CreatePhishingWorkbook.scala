package it.evadid.workbook.content.wip

import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.interactions.table.*
import it.evadid.workbook.interactions.text.*
import it.evadid.workbook.elements.structure.Workbook

/** Partial adaptation: mailbox, warning signs, Unicode/domain analysis and malware exercises. */
case class CreatePhishingWorkbook() extends WorkbookFactory {
  override def workbookId: WorkbookId = WorkbookId("workbookPhishing")

  private def reflections(keys: String*) = reflectionPrompts("digitalWorkbooks", "phishing", keys)

  override def createWorkbook: Workbook = workbook("digitalWorkbooks/phishingWorkbookTitle", List(
    section(ElementId("phishing-mailbox"), "digitalWorkbooks/phishingMailboxSectionTitle", List(
      container(ElementId("grandpa-inbox"), "digitalWorkbooks/phishingMailboxExerciseTitle", List(
        contentDisplay(ElementId("grandpa-inbox-instructions"), "digitalWorkbooks/phishingMailboxInstructions"),
        PhishingMailboxData.mailbox(ElementId("phishing-original-mailbox"))
      )),
      container(ElementId("write-emails-simulation"), "digitalWorkbooks/phishingMailboxPracticeTitle", List(
        contentDisplay(ElementId("grandpa-inbox-practice"), "digitalWorkbooks/phishingMailboxPracticeInstructions"),
        PhishingMailboxData.practiceMailbox(ElementId("phishing-local-practice"))
      ))
    )),
    section(ElementId("phishing-warning-signs"), "digitalWorkbooks/phishingWarningTitle", List(container(ElementId("phishing-warning-signs-box"), "digitalWorkbooks/phishingWarningTitle", List(
      contentDisplay(ElementId("phishing-warning-task"), "digitalWorkbooks/phishingWarningTask"), CreatePhishingWorkbook.warningEvidence
    ) ++ reflections("phishingLookFeel", "phishingSender", "phishingHiddenLink", "phishingIndependentCheck")))),
    section(ElementId("phishing-domains-unicode"), "digitalWorkbooks/phishingDomainTitle", List(container(ElementId("phishing-domains-lookalikes"), "digitalWorkbooks/phishingDomainTitle", List(
      contentDisplay(ElementId("phishing-domain-explanation"), "digitalWorkbooks/phishingDomainExplanation"), CreatePhishingWorkbook.domainParts,
      contentDisplay(ElementId("phishing-judgment-task"), "digitalWorkbooks/phishingJudgmentTask"), CreatePhishingWorkbook.domainJudgments,
      CreatePhishingWorkbook.unicodeComparison,
      contentDisplay(ElementId("phishing-unicode-task"), "digitalWorkbooks/phishingUnicodeTask"), CreatePhishingWorkbook.unicodeCodes
    ) ++ reflections("phishingUnicodeReason", "phishingUnicodeMitigation")))),
    section(ElementId("phishing-attachments"), "digitalWorkbooks/phishingAttachmentTitle", List(container(ElementId("phishing-attachments-malware"), "digitalWorkbooks/phishingAttachmentTitle", List(
      contentDisplay(ElementId("phishing-attachment-explanation"), "digitalWorkbooks/phishingAttachmentExplanation"), CreatePhishingWorkbook.attachmentRisk,
      contentDisplay(ElementId("phishing-malware-task"), "digitalWorkbooks/phishingMalwareTask"), CreatePhishingWorkbook.malwareTypes
    ) ++ reflections("phishingMalwareDifference", "phishingAttachmentResponse")))),
    section(ElementId("phishing-checklist"), "digitalWorkbooks/phishingChecklistTitle", List(container(ElementId("anti-phishing-checklist"), "digitalWorkbooks/phishingChecklistTitle", List(
      contentDisplay(ElementId("anti-phishing-checklist-task"), "digitalWorkbooks/phishingChecklistTask"), CreatePhishingWorkbook.checklist
    ) ++ reflections("phishingUncertain", "phishingFinalReassessment"))))
  ), User("Marvin Kretschmer", UserId("author-phishing-marvin-kretschmer"), ""))
}

object CreatePhishingWorkbook {
  private def id(key: String) = LanguageMapContentId(s"digitalWorkbooks/$key")

  val warningEvidence = AnswerTableInteraction.editable(ElementId("phishing-warning-evidence"), "digitalWorkbooks", "phishingWarningTable",
    List("phishingAppearance", "phishingDisplayName", "phishingLink", "phishingDomain"),
    List("phishingObservation", "phishingRequestedAction", "phishingCheck"))
  // These three source examples use simple suffixes; this is not a public-suffix resolver.
  val domainParts = AnswerTableInteraction(ElementId("phishing-domain-parts"), id("phishingDomainTable"),
    List("phishingPlanetarium", "phishingDfb", "phishingSparkasse").map(id),
    List(id("phishingHostname"), id("phishingRegisteredDomain")),
    List(("www.planetarium.berlin", "planetarium.berlin"), ("www.dfb.fanshop.io", "fanshop.io"),
      ("www.sparkasse.de.suport.ru", "suport.ru")).map((host, domain) =>
      List(EditableTableCell(Some(List(host))), EditableTableCell(Some(List(domain))))))
  val domainJudgments = AnswerTableInteraction.editable(ElementId("phishing-domain-judgments"), "digitalWorkbooks", "phishingJudgmentTable",
    List("phishingGoogleSpoof", "phishingApple", "phishingYoutubeSpoof", "phishingPaypal", "phishingInstagramSpoof"),
    List("phishingJudgment", "phishingEvidence"))
  val unicodeComparison = UnicodeComparisonInteraction(ElementId("phishing-unicode"), id("phishingUnicodeTitle"),
    UnicodeComparisonAnswer("paypal.com", "payраI.com")) // Cyrillic р/а and Latin capital I, as in T2.
  val unicodeCodes = AnswerTableInteraction(ElementId("phishing-unicode-codes"), id("phishingCodeTable"),
    List("phishingCodeA", "phishingCodeLowerA", "phishingCodeEszett", "phishingCodeNet", "phishingCodeEmoji").map(id),
    List(id("phishingCodeSequence")), List("65", "97", "223", "1053 1077 1090", "127757").map(code => List(EditableTableCell(Some(List(code))))))
  val attachmentRisk = AnswerTableInteraction.editable(ElementId("phishing-attachment-risk"), "digitalWorkbooks", "phishingAttachmentTable",
    List("phishingFileJpg", "phishingFileExe", "phishingFileZip", "phishingFileDocx", "phishingFileDocm", "phishingFilePdf"),
    List("phishingExtension", "phishingPossibleRisk", "phishingEvidence"))
  val malwareTypes = AnswerTableInteraction(ElementId("phishing-malware-types"), id("phishingMalwareTable"),
    List("phishingAdwareObservation", "phishingRansomObservation", "phishingSpyObservation").map(id),
    List(id("phishingMalwareType")), List("Adware", "Ransomware", "Spyware").map(kind =>
      List(EditableTableCell(Some(List(kind)), List("Adware", "Keylogger", "Spyware", "Ransomware")))))
  val checklist = AnswerTableInteraction.editable(ElementId("phishing-final-checklist"), "digitalWorkbooks", "phishingChecklistTable",
    (1 to 5).map(i => s"phishingMeasure$i").toList, List("phishingMeasure", "phishingDescription", "phishingReason"))
}
