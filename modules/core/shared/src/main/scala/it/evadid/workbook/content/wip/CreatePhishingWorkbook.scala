package it.evadid.workbook.content.wip

import it.evadid.core.datastructures.language.AppLanguage.{Danish, English, German}
import it.evadid.core.datastructures.language.LanguageConfig
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookId}
import it.evadid.workbook.abstractions.grading.AcceptedAnswer
import it.evadid.workbook.elements.display.{ColumnPanel, MailSortingSolution}
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{HintLabel, SafetyLabel, StoryLabel, TeacherLabel, TermLabel}
import it.evadid.workbook.elements.structure.{ExerciseGroup, Workbook}
import it.evadid.workbook.interactions.basic.TextInteraction.TextCheck
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import it.evadid.workbook.interactions.imageMarks.ImageMarksInteraction
import it.evadid.workbook.interactions.table.*
import it.evadid.workbook.interactions.text.{UnicodeComparisonAnswer, UnicodeComparisonInteraction, UnicodeText}
import it.evadid.workbook.session.user.{User, UserId}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.content.SharedHeadings
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.display.LabeledWorkbookElement
import it.evadid.workbook.elements.structure.ExerciseContainer
import it.evadid.workbook.elements.structure.WorkbookSection
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.assignment.AssignmentInteraction
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.interactions.basic.LabeledCheckboxInteraction

/** Marvin Kretschmer's phishing workbook: the teacher's opening slide with the mail simulator, the six sections of
  * `WorkbookPhishing.pdf` and its ten modules, word for word in the language map `phishingWorkbook`. The modules follow
  * section 4, which asks learners to choose some of them. Every box of the original is a box here: an information
  * box keeps its title, a task box has a heading on what the task is about, and the text leading to a box opens it.
  * What differs from the original:
  * [phishing workbook](docs/lookandfeel/workbooks/phishing.md).
  */
case class CreatePhishingWorkbook() extends WorkbookFactory {
  import CreatePhishingWorkbook.*

  private val group = "phishingWorkbook"

  private val key = LanguageMapContentId.inGroup(group)

  override val workbookId: WorkbookId = WorkbookId("workbookPhishing")

  override val languages: LanguageConfig = LanguageConfig(List(German, English, Danish), Some(German))

  private val malwareKinds = List("adware", "keylogger", "spyware", "ransomware")

  override def createWorkbook: Workbook = workbook(key("title"), List(start, whatIsPhishing, dangers, whyItWorks,
    methods, lookAndFeel, displayName, hiddenUrls, domainSpoofing, network, unicodeSpoofing, psychology, spearPhishing,
    malware, espionage, unmasking, checklist), User("Marvin Kretschmer", UserId("author-phishing-marvin-kretschmer"), ""))

  /** The sorting exercise at the start, whose solution the teacher box shows. */
  private val mailbox = ElementId("phishing-original-mailbox")

  private def start = {
    WorkbookSection.titled(ElementId("phishing-start"), key("startTitle"), List(
      ExerciseContainer.text(ElementId("phishing-start-subtitle"), SharedHeadings.overview, key("subtitle")),
      LabeledWorkbookElement.text(ElementId("phishing-start-scenario-box"), key("scenario"), key("startScenario"), StoryLabel),
      ExerciseContainer(ElementId("phishing-start-task-box"), key("startTaskTitle"), List(
        ContentDisplay.text(ElementId("phishing-start-task"), key("startTask")),
        ContentDisplay.text(ElementId("phishing-start-mailbox-steps"), key("mailboxSteps")),
        PhishingMailboxData.mailbox(mailbox),
        LabeledWorkbookElement.group(ElementId("phishing-start-teacher-box"), key("teacherTitle"), TeacherLabel, List(
          ContentDisplay.text(ElementId("phishing-start-teacher-notes"), key("teacherNotes")),
          ContentDisplay.text(ElementId("phishing-start-teacher-solution"), key("teacherSolution")),
          MailSortingSolution(ElementId("phishing-start-teacher-sorting"), mailbox)))))))
  }

  private def whatIsPhishing = {
    WorkbookSection.titled(ElementId("phishing-s1"), key("s1Title"), List(
      ExerciseContainer(ElementId("phishing-s1-count-box"), key("s1CountTitle"), List(
        ContentDisplay.text(ElementId("phishing-s1-intro"), key("s1Intro")),
        ContentDisplay.text(ElementId("phishing-s1-count-task"), key("s1CountTask")),
        TextInteraction(ElementId("phishing-s1-count-answer")))),
      LabeledWorkbookElement.text(ElementId("phishing-s1-what-box"), key("s1WhatBox"), key("s1What"), TermLabel),
      ExerciseContainer(ElementId("phishing-s1-example-box"), key("s1ExampleTitle"), List(
        ContentDisplay.text(ElementId("phishing-s1-example-lead"), key("s1ExampleLead")),
        ContentDisplay.text(ElementId("phishing-s1-example-mail"), key("exampleMail")),
        ContentDisplay.text(ElementId("phishing-s1-example-website"), key("exampleWebsite")))),
      ExerciseContainer(ElementId("phishing-s1-true-false-box"), key("s1TrueFalseTitle"), List(
        ContentDisplay.text(ElementId("phishing-s1-true-false-task"), key("s1TrueFalseTask")),
        AssignmentInteraction.scale(ElementId("phishing-s1-true-false-scale"), (1 to 5).map(i => s"s1Statement$i").map(k => WorkbookContent(key(k))), List(WorkbookContent(key("true")), WorkbookContent(key("false"))), Some(List(1, 1, 0, 0, 1))))),
      ExerciseContainer(ElementId("phishing-s1-process-lead-box"), key("s1ProcessTitle"), List(
        ContentDisplay.text(ElementId("phishing-s1-process-lead"), key("s1ProcessLead")),
        LabeledWorkbookElement.text(ElementId("phishing-s1-process-box"), key("s1ProcessBox"), key("s1Process"), TermLabel))),
      ExerciseContainer(ElementId("phishing-s1-order-box"), key("s1OrderTitle"), List(
        ContentDisplay.text(ElementId("phishing-s1-order-lead"), key("s1OrderLead")),
        ContentDisplay.text(ElementId("phishing-s1-order-task"), key("s1OrderTask")),
        ReorderInteraction.texts(ElementId("phishing-s1-order-reorder"), (1 to 5).map(i => key(s"s1Step$i")), seed = 3))),
      ExerciseContainer(ElementId("phishing-s1-features-box"), key("s1FeaturesTitle"), List(
        ContentDisplay.text(ElementId("phishing-s1-features-lead"), key("s1FeaturesLead")),
        ContentDisplay.text(ElementId("phishing-s1-features-task"), key("s1FeaturesTask")),
        ContentDisplay.text(ElementId("phishing-s1-features"), key("s1Features")),
        AnswerTableInteraction.editable(ElementId("phishing-s1-features-table"), key("s1FeaturesTitle"), (1 to 3).map(i => key(s"row$i")), List(key("s1OwnFeature")), Some(key("nr"))))),
      ExerciseContainer(ElementId("phishing-s1-subjects-box"), key("s1SubjectsTitle"), List(
        ContentDisplay.text(ElementId("phishing-s1-subjects-task"), key("s1SubjectsTask")),
        AnswerTableInteraction.editable(ElementId("phishing-s1-subjects-table"), key("s1SubjectsTitle"), (1 to 3).map(i => key(s"row$i")), List(key("s1Subject")), Some(key("nr"))))),
      ExerciseContainer(ElementId("phishing-s1-simple-features-lead-box"), key("s1SimpleFeaturesTitle"), List(
        ContentDisplay.text(ElementId("phishing-s1-simple-features-lead"), key("s1SimpleFeaturesLead")),
        LabeledWorkbookElement.text(ElementId("phishing-s1-simple-features-box"), key("s1SimpleFeaturesBox"), key("s1SimpleFeatures"), TermLabel))),
      ExerciseContainer(ElementId("phishing-s1-match-box"), key("s1MatchTitle"), List(
        ContentDisplay.text(ElementId("phishing-s1-match-task"), key("s1MatchTask")),
        ContentDisplay.text(ElementId("phishing-s1-match-mail"), key("s1MatchMail")),
        AssignmentInteraction.matching(ElementId("phishing-s1-match-matching"), None, features.map(k => WorkbookContent(key(k))), (1 to 6).map(i => s"box$i").map(k => WorkbookContent(key(k))), Some(featureBoxes)))),
      ExerciseContainer(ElementId("phishing-s1-again-box"), key("mailboxAgainTitle"), List(
        ContentDisplay.text(ElementId("phishing-s1-again-lead"), key("s1AgainLead")),
        ContentDisplay.text(ElementId("phishing-s1-again-task"), key("mailboxAgainTask")),
        ContentDisplay.text(ElementId("phishing-s1-mailbox-steps"), key("mailboxSteps")),
        PhishingMailboxData.mailbox(ElementId("phishing-s1-mailbox")),
        ContentDisplay.text(ElementId("phishing-s1-mailbox-count"), key("mailboxCount")),
        TextInteraction(ElementId("phishing-s1-again-count-answer")))),
      LabeledWorkbookElement.text(ElementId("phishing-s1-outlook-box"), key("s1WhatBox"), key("s1Outlook"), TermLabel)))
  }

  private def dangers = {
    WorkbookSection.titled(ElementId("phishing-s2"), key("s2Title"), List(
      LabeledWorkbookElement.text(ElementId("phishing-s2-scenario-box"), key("scenario"), key("s2Julian"), StoryLabel),
      ExerciseContainer(ElementId("phishing-s2-perspective-box"), key("s2PerspectiveTitle"), List(
        ContentDisplay.text(ElementId("phishing-s2-perspective-task"), key("s2PerspectiveTask")),
        ContentDisplay.text(ElementId("phishing-s2-perspective"), key("s2Perspective")),
        TextInteraction(ElementId("phishing-s2-perspective-answer")))),
      LabeledWorkbookElement.text(ElementId("phishing-s2-danger-box"), key("s2DangerBox"), key("s2Danger"), TermLabel),
      ExerciseContainer(ElementId("phishing-s2-crimes-box"), key("s2CrimesTitle"), List(
        ContentDisplay.text(ElementId("phishing-s2-crimes-task"), key("s2CrimesTask")),
        ContentDisplay.text(ElementId("phishing-s2-crimes"), key("s2Crimes")),
        TextInteraction(ElementId("phishing-s2-crimes-answer")))),
      LabeledWorkbookElement.text(ElementId("phishing-s2-credentials-box"), key("s2CredentialsBox"), key("s2Credentials"), TermLabel),
      ExerciseContainer(ElementId("phishing-s2-methods-box"), key("s2MethodsTitle"), List(
        ContentDisplay.text(ElementId("phishing-s2-methods-task"), key("s2MethodsTask")),
        AssignmentInteraction.scale(ElementId("phishing-s2-methods-scale"), List(WorkbookContent(key("s2Password")), WorkbookContent(key("s2Fingerprint")), WorkbookContent(key("s2AppConfirmation")), WorkbookContent(key("s2CardPin")), WorkbookContent(key("s2CardAtm"))), List(WorkbookContent(key("knowledge")), WorkbookContent(key("ownership")), WorkbookContent(key("inherence"))), Some(List(0, 2, 1, 0, 1))),
        ContentDisplay.text(ElementId("phishing-s2-app-footnote"), key("s2AppFootnote")))),
      ExerciseContainer(ElementId("phishing-s2-more-methods-box"), key("s2MoreMethodsTitle"), List(
        ContentDisplay.text(ElementId("phishing-s2-more-methods-task"), key("s2MoreMethodsTask")),
        ContentDisplay.text(ElementId("phishing-s2-more-methods"), key("s2MoreMethods")),
        AnswerTableInteraction.editable(ElementId("phishing-s2-more-methods-table"), key("s2MoreMethodsTitle"), List(key("s2Method1"), key("s2Method2")), List(key("s2Method"), key("s2CredentialType"))))),
      ExerciseContainer(ElementId("phishing-s2-phishable-box"), key("s2PhishableTitle"), List(
        ContentDisplay.text(ElementId("phishing-s2-phishable-task"), key("s2PhishableTask")),
        ContentDisplay.text(ElementId("phishing-s2-phishable"), key("s2Phishable")),
        AnswerTableInteraction(ElementId("phishing-s2-phishable-table"), key("s2PhishableTitle"), List(key("s2Password"), key("s2BankCard"), key("s2App"), key("s2CardPin")), List(key("s2Obtainable"), key("s2Why")), List.fill(4)(List(EditableTableCell.binary(key("yes"), key("no")), EditableTableCell())), Some(key("s2Credential"))))),
      ExerciseContainer(ElementId("phishing-s2-compare-box"), key("s2CompareTitle"), List(
        ContentDisplay.text(ElementId("phishing-s2-compare-task"), key("s2CompareTask")),
        ContentDisplay.text(ElementId("phishing-s2-compare"), key("s2Compare")),
        AnswerTableInteraction.editable(ElementId("phishing-s2-compare-table"), key("s2CompareTitle"), List(key("knowledge"), key("ownership")), List(key("explanation")), Some(key("credentialKind"))))),
      ExerciseContainer(ElementId("phishing-s2-reuse-box"), key("s2ReuseTitle"), List(
        ContentDisplay.text(ElementId("phishing-s2-reuse-task"), key("s2ReuseTask")),
        ContentDisplay.text(ElementId("phishing-s2-reuse"), key("s2Reuse")),
        AnswerTableInteraction.editable(ElementId("phishing-s2-reuse-table"), key("s2ReuseTitle"), List(key("knowledge"), key("ownership")), List(key("explanation")), Some(key("credentialKind"))))),
      ExerciseContainer(ElementId("phishing-s2-two-factor-box"), key("s2TwoFactorTitle"), List(
        ContentDisplay.text(ElementId("phishing-s2-two-factor-task"), key("s2TwoFactorTask")),
        ContentDisplay.text(ElementId("phishing-s2-two-factor"), key("s2TwoFactor")),
        TextInteraction(ElementId("phishing-s2-two-factor-answer")))),
      ExerciseContainer(ElementId("phishing-s2-two-factor-safety-box"), key("s2TwoFactorSafetyTitle"), List(ContentDisplay.text(ElementId("phishing-s2-two-factor-safety-task"), key("s2TwoFactorSafetyTask")), TextInteraction(ElementId("phishing-s2-two-factor-safety-answer")))),
      ExerciseContainer(ElementId("phishing-s2-two-factor-setup-box"), key("s2TwoFactorSetupTitle"), List(ContentDisplay.text(ElementId("phishing-s2-two-factor-setup-task"), key("s2TwoFactorSetupTask")), TextInteraction(ElementId("phishing-s2-two-factor-setup-answer"))))))
  }

  private def whyItWorks = {
    WorkbookSection.titled(ElementId("phishing-s3"), key("s3Title"), List(
      ExerciseContainer(ElementId("phishing-s3-guess-box"), key("s3GuessTitle"), List(
        ContentDisplay.text(ElementId("phishing-s3-lead"), key("s3Lead")),
        ContentDisplay.text(ElementId("phishing-s3-guess-task"), key("s3GuessTask")),
        TextInteraction(ElementId("phishing-s3-guess-answer")))),
      LabeledWorkbookElement.text(ElementId("phishing-s3-social-box"), key("s3SocialBox"), key("s3Social"), TermLabel),
      ExerciseContainer(ElementId("phishing-s3-goal-box"), key("s3GoalTitle"), List(
        ContentDisplay.text(ElementId("phishing-s3-goal-task"), key("s3GoalTask")),
        ContentDisplay.text(ElementId("phishing-s3-goal"), key("s3Goal")),
        TextInteraction(ElementId("phishing-s3-goal-answer")))),
      ExerciseContainer(ElementId("phishing-s3-attacks-box"), key("s3AttacksTitle"), List(
        ContentDisplay.text(ElementId("phishing-s3-attacks-task"), key("s3AttacksTask")),
        AssignmentInteraction.scale(ElementId("phishing-s3-attacks-scale"), (1 to 4).map(i => s"s3Attack$i").map(k => WorkbookContent(key(k))), List(WorkbookContent(key("yes")), WorkbookContent(key("no"))), Some(List(0, 1, 1, 0))))),
      ExerciseContainer(ElementId("phishing-s3-special-box"), key("s3SpecialTitle"), List(
        ContentDisplay.text(ElementId("phishing-s3-special-task"), key("s3SpecialTask")),
        ContentDisplay.text(ElementId("phishing-s3-special"), key("s3Special")),
        TextInteraction(ElementId("phishing-s3-special-answer")))),
      LabeledWorkbookElement.text(ElementId("phishing-s3-hint-box"), key("s3HintBox"), key("s3Hint"), HintLabel),
      ExerciseContainer(ElementId("phishing-s3-definition-box"), key("s3DefinitionTitle"), List(
        ContentDisplay.text(ElementId("phishing-s3-definition-lead"), key("s3DefinitionLead")),
        ContentDisplay.text(ElementId("phishing-s3-definition-task"), key("s3DefinitionTask")),
        ContentDisplay.text(ElementId("phishing-s3-definition"), key("s3Definition")),
        TextInteraction(ElementId("phishing-s3-definition-answer")))),
      ExerciseContainer(ElementId("phishing-s3-mats-box"), key("s3MatsTitle"), List(
        ContentDisplay.text(ElementId("phishing-s3-mats-lead"), key("s3MatsLead")),
        LabeledWorkbookElement.text(ElementId("phishing-s3-scenario-box"), key("scenario"), key("s3Mats"), StoryLabel))),
      ExerciseContainer(ElementId("phishing-s3-answer-box"), key("s3AnswerTitle"), List(
        ContentDisplay.text(ElementId("phishing-s3-answer-task"), key("s3AnswerTask")),
        ContentDisplay.text(ElementId("phishing-s3-answer"), key("s3Answer")),
        TextInteraction(ElementId("phishing-s3-answer-answer"))))))
  }

  private def methods = {
    def done(module: String) = LabeledCheckboxInteraction(ElementId(s"phishing-s4-done-${nameFromKey(module)}"), key(module))
    WorkbookSection.titled(ElementId("phishing-s4"), key("s4Title"), List(
      ExerciseContainer(ElementId("phishing-s4-modules-box"), key("s4ModulesTitle"), List(
        ContentDisplay.text(ElementId("phishing-s4-lead"), key("s4Lead")),
        ContentDisplay.text(ElementId("phishing-s4-modules-task"), key("s4ModulesTask")),
        ContentDisplay.text(ElementId("phishing-s4-modules"), key("s4Modules")),
        ContentDisplay.text(ElementId("phishing-s4-warnings"), key("s4Warnings")),
        done("s4LookFeel"),
        done("s4Sender"),
        done("s4HiddenLinks"),
        done("s4Spoofing1"),
        ContentDisplay.text(ElementId("phishing-s4-technical"), key("s4Technical")),
        done("s4Network"),
        done("s4Spoofing2"),
        ContentDisplay.text(ElementId("phishing-s4-deepening"), key("s4Deepening")),
        done("s4Psychology"),
        done("s4Spear"),
        done("s4Malware"),
        done("s4Politics"),
        ContentDisplay.text(ElementId("phishing-s4-footnote"), key("s4Footnote"))))))
  }

  private def lookAndFeel = {
    WorkbookSection.titled(ElementId("phishing-w1"), key("w1Title"), List(
      ExerciseContainer(ElementId("phishing-w1-real-box"), key("w1RealTitle"), (List(ContentDisplay.text(ElementId("phishing-w1-mail-lead"), key("mailLead")), ContentDisplay.text(ElementId("phishing-w1-mail"), key("w1Mail"))) ++ List(ContentDisplay.text(ElementId("phishing-w1-real-task"), key("w1RealTask")), TextInteraction(ElementId("phishing-w1-real-answer"))))),
      LabeledWorkbookElement.text(ElementId("phishing-w1-explanation-box"), key("w1Box"), key("w1Explanation"), TermLabel),
      ExerciseContainer(ElementId("phishing-w1-how-box"), key("w1HowTitle"), List(ContentDisplay.text(ElementId("phishing-w1-how-task"), key("w1HowTask")), TextInteraction(ElementId("phishing-w1-how-answer")))),
      ExerciseContainer(ElementId("phishing-w1-goal-box"), key("w1GoalTitle"), List(ContentDisplay.text(ElementId("phishing-w1-goal-task"), key("w1GoalTask")), TextInteraction(ElementId("phishing-w1-goal-answer")))),
      ExerciseContainer(ElementId("phishing-w1-unforgeable-box"), key("w1UnforgeableTitle"), List(ContentDisplay.text(ElementId("phishing-w1-unforgeable-task"), key("w1UnforgeableTask")), TextInteraction(ElementId("phishing-w1-unforgeable-answer")))),
      ExerciseContainer(ElementId("phishing-w1-measure-box"), key("measure"), List(
        ContentDisplay.text(ElementId("phishing-w1-measure-task"), key("measureTask")),
        TextInteraction(ElementId("phishing-w1-measure-answer"))))))
  }

  private def displayName = {
    WorkbookSection.titled(ElementId("phishing-w2"), key("w2Title"), List(
      ExerciseContainer(ElementId("phishing-w2-grandpa-box"), key("w2GrandpaTitle"), (List(ContentDisplay.text(ElementId("phishing-w2-mail-lead"), key("mailLead")), ContentDisplay.text(ElementId("phishing-w2-mail"), key("w2Mail"))) ++ List(ContentDisplay.text(ElementId("phishing-w2-grandpa-task"), key("w2GrandpaTask")), ContentDisplay.text(ElementId("phishing-w2-grandpa"), key("w2Grandpa")), TextInteraction(ElementId("phishing-w2-grandpa-answer"))))),
      LabeledWorkbookElement.group(ElementId("phishing-w2-explanation-box"), key("w2Box"), TermLabel, List(
        ContentDisplay.text(ElementId("phishing-w2-explanation"), key("w2Explanation")),
        ColumnPanel(ElementId("phishing-w2-images"), List(
          ContentDisplay.text(ElementId("phishing-w2-image-with-address"), key("w2ImageWithAddress")),
          ContentDisplay.text(ElementId("phishing-w2-image-without-address"), key("w2ImageWithoutAddress")))),
        ContentDisplay.text(ElementId("phishing-w2-explanation-end"), key("w2ExplanationEnd")))),
      ExerciseContainer(ElementId("phishing-w2-why-box"), key("w2WhyTitle"), List(
        ContentDisplay.text(ElementId("phishing-w2-why-task"), key("w2WhyTask")),
        ContentDisplay.text(ElementId("phishing-w2-why"), key("w2Why")),
        TextInteraction(ElementId("phishing-w2-why-answer")))),
      ExerciseContainer(ElementId("phishing-w2-try-box"), key("w2TryTitle"), List(
        ContentDisplay.text(ElementId("phishing-w2-try-lead"), key("w2TryLead")),
        ContentDisplay.text(ElementId("phishing-w2-try-task"), key("w2TryTask")),
        ContentDisplay.text(ElementId("phishing-w2-try"), key("w2Try")))),
      ExerciseContainer(ElementId("phishing-w2-experience-box"), key("w2ExperienceTitle"), List(
        ContentDisplay.text(ElementId("phishing-w2-experience-task"), key("w2ExperienceTask")),
        ContentDisplay.text(ElementId("phishing-w2-experience"), key("w2Experience")),
        TextInteraction(ElementId("phishing-w2-experience-answer")))),
      ExerciseContainer(ElementId("phishing-w2-measure-box"), key("measure"), List(
        ContentDisplay.text(ElementId("phishing-w2-measure-task"), key("measureTask")),
        TextInteraction(ElementId("phishing-w2-measure-answer"))))))
  }

  private def hiddenUrls = {
    WorkbookSection.titled(ElementId("phishing-w3"), key("w3Title"), List(
      ExerciseContainer(ElementId("phishing-w3-feature-box"), key("w3FeatureTitle"), (List(ContentDisplay.text(ElementId("phishing-w3-mail-lead"), key("mailLead")), ContentDisplay.text(ElementId("phishing-w3-mail"), key("w3Mail"))) ++ List(ContentDisplay.text(ElementId("phishing-w3-lead"), key("w3Lead")), ContentDisplay.text(ElementId("phishing-w3-feature-task"), key("w3FeatureTask")), ContentDisplay.text(ElementId("phishing-w3-feature"), key("w3Feature")),
        TextInteraction(ElementId("phishing-w3-feature-answer"))))),
      LabeledWorkbookElement.text(ElementId("phishing-w3-links-box"), key("w3LinksBox"), key("w3Links"), TermLabel),
      LabeledWorkbookElement.group(ElementId("phishing-w3-hidden-box"), key("w3HiddenBox"), TermLabel, List(
        ContentDisplay.text(ElementId("phishing-w3-hidden"), key("w3Hidden")),
        ColumnPanel(ElementId("phishing-w3-examples"), List(
          ContentDisplay.text(ElementId("phishing-w3-example-button"), key("w3ExampleButton")),
          ContentDisplay.text(ElementId("phishing-w3-example-qr-code"), key("w3ExampleQrCode")))))),
      ExerciseContainer(ElementId("phishing-w3-find-box"), key("w3FindTitle"), List(
        ContentDisplay.text(ElementId("phishing-w3-find-task"), key("w3FindTask")),
        ColumnPanel(ElementId("phishing-w3-find-mails"), PhishingMailboxData.linkMails.zipWithIndex.map((mail, index) =>
          ExerciseGroup(ElementId(s"phishing-w3-find-mail-${index + 1}"), List(
            ContentDisplay.text(ElementId(s"phishing-w3-find-mail${index + 1}"), key(s"w3FindMail${index + 1}")),
            PhishingMailboxData.preview(ElementId(s"phishing-w3-find-mail-${index + 1}-preview"), mail))))),
        AnswerTableInteraction(ElementId("phishing-w3-find-table"), key("w3FindTitle"), List(key("w3ClickHere"), key("w3Discount"), key("w3Google")), List(key("w3HiddenUrl")), PhishingMailboxData.linkTargets.map(url => List(EditableTableCell(Some(AcceptedAnswer.spellings(urlSpellings(url)*))))), Some(key("w3Anchors"))))),
      ExerciseContainer(ElementId("phishing-w3-goal-box"), key("w3GoalTitle"), List(ContentDisplay.text(ElementId("phishing-w3-goal-task"), key("w3GoalTask")), TextInteraction(ElementId("phishing-w3-goal-answer")))),
      ExerciseContainer(ElementId("phishing-w3-measure-box"), key("measure"), List(
        ContentDisplay.text(ElementId("phishing-w3-measure-task"), key("measureTask")),
        TextInteraction(ElementId("phishing-w3-measure-answer"))))))
  }

  /** The beginning shared by "Warnzeichen 4" and its extended version "Technische Aspekte 2"; learners do only one. */
  private def spoofingBasics(chapter: String): Seq[WorkbookElement] = {
    List(
    ExerciseContainer(ElementId(s"phishing-$chapter-spoof-suspicious-box"), key("spoofSuspiciousTitle"), List(ContentDisplay.text(ElementId(s"phishing-$chapter-mail-lead"), key("mailLead")), ContentDisplay.text(ElementId(s"phishing-$chapter-spoof-suspicious-task"), key("spoofSuspiciousTask")), ContentDisplay.text(ElementId(s"phishing-$chapter-spoof-suspicious"), key("spoofSuspicious")),
      ImageMarksInteraction(ElementId(s"phishing-$chapter-spoof-suspicious-marks"), key("klarnaMail"), Some(key("suspiciousWhy"))))),
    ExerciseContainer(ElementId(s"phishing-$chapter-domains-lead-box"), key("domainsTitle"), List(
      ContentDisplay.text(ElementId(s"phishing-$chapter-domains-lead"), key("domainsLead")),
      LabeledWorkbookElement.group(ElementId(s"phishing-$chapter-domains-box"), key("domainsBox"), TermLabel, List(
        ContentDisplay.text(ElementId(s"phishing-$chapter-domains"), key("domains")),
        ContentDisplay.text(ElementId(s"phishing-$chapter-domains-url-image"), key("domainsUrlImage")),
        ContentDisplay.text(ElementId(s"phishing-$chapter-domains-parts"), key("domainsParts")),
        ContentDisplay.text(ElementId(s"phishing-$chapter-domains-end"), key("domainsEnd")))))),
    ExerciseContainer(ElementId(s"phishing-$chapter-main-address-box"), key("mainAddressTitle"), List(
      ContentDisplay.text(ElementId(s"phishing-$chapter-main-address-task"), key("mainAddressTask")),
      AnswerTableInteraction(ElementId(s"phishing-$chapter-main-address-table"), key("mainAddressTitle"), List(key("urlPlanetarium"), key("urlDfb"), key("urlSparkasse")), List(key("mainAddress")), List("planetarium.berlin", "fanshop.io", "suport.ru").map(domain => List(EditableTableCell(Some(AcceptedAnswer.spellings(domain))))), Some(key("website"))))),
    ExerciseContainer(ElementId(s"phishing-$chapter-klarna-research-box"), key("klarnaResearchTitle"), List(
      ContentDisplay.text(ElementId(s"phishing-$chapter-klarna-research-task"), key("klarnaResearchTask")),
      ContentDisplay.text(ElementId(s"phishing-$chapter-klarna-research"), key("klarnaResearch")),
      TextInteraction(ElementId(s"phishing-$chapter-klarna-research-answer"), check = Some(TextCheck(AcceptedAnswer.spellings(urlSpellings("klarna.com")*)))))),
    ExerciseContainer(ElementId(s"phishing-$chapter-klarna-difference-box"), key("klarnaDifferenceTitle"), List(ContentDisplay.text(ElementId(s"phishing-$chapter-klarna-difference-task"), key("klarnaDifferenceTask")), TextInteraction(ElementId(s"phishing-$chapter-klarna-difference-answer")))),
    LabeledWorkbookElement.text(ElementId(s"phishing-$chapter-spoofing-box"), key("spoofingBox"), key("spoofing"), TermLabel),
    ExerciseContainer(ElementId(s"phishing-$chapter-trust-box"), key("trustTitle"), List(
      ContentDisplay.text(ElementId(s"phishing-$chapter-trust-task"), key("trustTask")),
      ContentDisplay.text(ElementId(s"phishing-$chapter-trust"), key("trust")),
      AnswerTableInteraction(ElementId(s"phishing-$chapter-trust-table"), key("trustTitle"), List(key("addrGoogle"), key("addrApple"), key("addrYoutube"), key("addrPaypal"), key("addrInstagram")), List(key("trustYesNo"), key("original")), imitated.map(original => List(EditableTableCell.binary(key("yes"), key("no"), Some(original.isEmpty)), EditableTableCell(Option.when(original.nonEmpty)(AcceptedAnswer.spellings(original*))))), Some(key("emailOrUrl"))))),
    ExerciseContainer(ElementId(s"phishing-$chapter-spoof-why-box"), key("spoofWhyTitle"), List(
      ContentDisplay.text(ElementId(s"phishing-$chapter-spoof-why-task"), key("spoofWhyTask")),
      ContentDisplay.text(ElementId(s"phishing-$chapter-spoof-why"), key("spoofWhy")),
      TextInteraction(ElementId(s"phishing-$chapter-spoof-why-answer")))))
  }

  private def domainSpoofing = {
    WorkbookSection.titled(ElementId("phishing-w4"), key("w4Title"), (spoofingBasics("w4") :+ ExerciseContainer(ElementId("phishing-w4-measure-box"), key("measure"), List(
      ContentDisplay.text(ElementId("phishing-w4-measure-task"), key("measureTask")),
      TextInteraction(ElementId("phishing-w4-measure-answer"))))))
  }

  private def unicodeSpoofing = {
    WorkbookSection.titled(ElementId("phishing-t2"), key("t2Title"), (spoofingBasics("t2") ++ List(
      ExerciseContainer(ElementId("phishing-t2-lookalike-box"), key("t2LookalikeTitle"), List(
        ContentDisplay.text(ElementId("phishing-t2-lookalike-lead"), key("t2LookalikeLead")),
        ContentDisplay.text(ElementId("phishing-t2-lookalike-task"), key("t2LookalikeTask")),
        ContentDisplay.text(ElementId("phishing-t2-lookalike"), key("t2Lookalike")),
        TextInteraction(ElementId("phishing-t2-lookalike-answer")))),
      ExerciseContainer(ElementId("phishing-t2-characters-lead-box"), key("t2CharactersTitle"), List(
        ContentDisplay.text(ElementId("phishing-t2-characters-lead"), key("t2CharactersLead")),
        LabeledWorkbookElement.group(ElementId("phishing-t2-characters-box"), key("t2CharactersBox"), TermLabel, List(
          ContentDisplay.text(ElementId("phishing-t2-characters"), key("t2Characters")),
          ContentDisplay.text(ElementId("phishing-t2-characters-caption"), key("t2CharactersCaption")),
          ContentDisplay.text(ElementId("phishing-t2-characters-table"), key("t2CharactersTable")))))),
      ExerciseContainer(ElementId("phishing-t2-name-box"), key("t2NameTitle"), List(
        ContentDisplay.text(ElementId("phishing-t2-name-task"), key("t2NameTask")),
        ContentDisplay.text(ElementId("phishing-t2-name"), key("t2Name")),
        TextInteraction(ElementId("phishing-t2-name-answer")))),
      ExerciseContainer(ElementId("phishing-t2-decode-box"), key("t2DecodeTitle"), List(
        ContentDisplay.text(ElementId("phishing-t2-decode-lead"), key("t2DecodeLead")),
        ContentDisplay.text(ElementId("phishing-t2-decode-task"), key("t2DecodeTask")),
        ContentDisplay.text(ElementId("phishing-t2-decode"), key("t2Decode")),
        TextInteraction(ElementId("phishing-t2-decode-answer"), check = Some(TextCheck(AcceptedAnswer.spellings("Passwort", "PASSWORT")))))),
      LabeledWorkbookElement.text(ElementId("phishing-t2-unicode-box"), key("t2UnicodeBox"), key("t2Unicode"), TermLabel),
      ExerciseContainer(ElementId("phishing-t2-sentence-box"), key("t2SentenceTitle"), List(
        ContentDisplay.text(ElementId("phishing-t2-converter-lead"), key("t2ConverterLead")),
        ContentDisplay.text(ElementId("phishing-t2-sentence-task"), key("t2SentenceTask")),
        ContentDisplay.text(ElementId("phishing-t2-sentence"), key("t2Sentence")),
        TextInteraction(ElementId("phishing-t2-sentence-answer"), check = Some(TextCheck(AcceptedAnswer.spellings(codePointSpellings(unicodeSentence)*)))))),
      ExerciseContainer(ElementId("phishing-t2-compare-box"), key("t2CompareTitle"), List(
        ContentDisplay.text(ElementId("phishing-t2-compare-lead"), key("t2CompareLead")),
        ContentDisplay.text(ElementId("phishing-t2-compare-task"), key("t2CompareTask")),
        ContentDisplay.text(ElementId("phishing-t2-compare"), key("t2Compare")),
        UnicodeComparisonInteraction(ElementId("phishing-unicode"), key("t2Converter"), UnicodeComparisonAnswer("goοɡle.com", "google.com")),
        TextInteraction(ElementId("phishing-t2-compare-answer")))),
      ExerciseContainer(ElementId("phishing-t2-relate-box"), key("t2RelateTitle"), List(
        ContentDisplay.text(ElementId("phishing-t2-relate-task"), key("t2RelateTask")),
        ContentDisplay.text(ElementId("phishing-t2-relate"), key("t2Relate")),
        TextInteraction(ElementId("phishing-t2-relate-answer")))),
      LabeledWorkbookElement.text(ElementId("phishing-t2-homograph-box"), key("t2HomographBox"), key("t2Homograph"), TermLabel),
      ExerciseContainer(ElementId("phishing-t2-statement-box"), key("t2StatementTitle"), List(
        ContentDisplay.text(ElementId("phishing-t2-statement-task"), key("t2StatementTask")),
        ContentDisplay.text(ElementId("phishing-t2-statement"), key("t2Statement")),
        TextInteraction(ElementId("phishing-t2-statement-answer")))),
      ExerciseContainer(ElementId("phishing-t2-url-trust-box"), key("t2UrlTrustTitle"), List(
        ContentDisplay.text(ElementId("phishing-t2-url-trust-task"), key("t2UrlTrustTask")),
        ContentDisplay.text(ElementId("phishing-t2-url-trust"), key("t2UrlTrust")),
        AnswerTableInteraction(ElementId("phishing-t2-url-trust-table"), key("t2UrlTrustTitle"), List(key("urlPaypalCyrillic"), key("urlGoogle"), key("urlAmazon"), key("urlEbayCyrillic")), List(key("trustYesNo"), key("reason")), List(false, true, false, false).map(trusted => List(EditableTableCell.binary(key("yes"), key("no"), Some(trusted)), EditableTableCell())), Some(key("urls"))))),
      ExerciseContainer(ElementId("phishing-t2-measure-box"), key("measure"), List(
        ContentDisplay.text(ElementId("phishing-t2-measure-task"), key("measureTask")),
        TextInteraction(ElementId("phishing-t2-measure-answer")))))))
  }

  private def network = {
    WorkbookSection.titled(ElementId("phishing-t1"), key("t1Title"), List(
      ExerciseContainer(ElementId("phishing-t1-open-box"), key("t1OpenTitle"), List(
        ContentDisplay.text(ElementId("phishing-t1-lead"), key("t1Lead")),
        ContentDisplay.text(ElementId("phishing-t1-open-task"), key("t1OpenTask")),
        ContentDisplay.text(ElementId("phishing-t1-open"), key("t1Open")),
        ContentDisplay.text(ElementId("phishing-t1-qr-code"), key("t1QrCode")),
        TextInteraction(ElementId("phishing-t1-open-answer")),
        ContentDisplay.text(ElementId("phishing-t1-http-lead"), key("t1HttpLead")),
        LabeledWorkbookElement.text(ElementId("phishing-t1-http-box"), key("t1HttpBox"), key("t1Http"), TermLabel))),
      ExerciseContainer(ElementId("phishing-t1-exchange-box"), key("t1ExchangeTitle"), List(
        ContentDisplay.text(ElementId("phishing-t1-exchange-task"), key("t1ExchangeTask")),
        ContentDisplay.text(ElementId("phishing-t1-exchange"), key("t1Exchange")),
        TextInteraction(ElementId("phishing-t1-exchange-answer")))),
      ExerciseContainer(ElementId("phishing-t1-valuable-box"), key("t1ValuableTitle"), List(
        ContentDisplay.text(ElementId("phishing-t1-valuable-task"), key("t1ValuableTask")),
        ContentDisplay.text(ElementId("phishing-t1-valuable"), key("t1Valuable")),
        TextInteraction(ElementId("phishing-t1-valuable-answer")))),
      LabeledWorkbookElement.text(ElementId("phishing-t1-mitm-box"), key("t1MitmBox"), key("t1Mitm"), TermLabel),
      ExerciseContainer(ElementId("phishing-t1-insecure-box"), key("t1InsecureTitle"), List(ContentDisplay.text(ElementId("phishing-t1-insecure-task"), key("t1InsecureTask")), TextInteraction(ElementId("phishing-t1-insecure-answer")))),
      LabeledWorkbookElement.text(ElementId("phishing-t1-https-box"), key("t1HttpsBox"), key("t1Https"), TermLabel),
      ExerciseContainer(ElementId("phishing-t1-encrypted-box"), key("t1EncryptedTitle"), List(
        ContentDisplay.text(ElementId("phishing-t1-encrypted-task"), key("t1EncryptedTask")),
        ContentDisplay.text(ElementId("phishing-t1-address-bar3"), key("t1AddressBar3")),
        ContentDisplay.text(ElementId("phishing-t1-address-bar4"), key("t1AddressBar4")),
        AssignmentInteraction.scale(ElementId("phishing-t1-encrypted-scale"), List(WorkbookContent(key("t1UrlTelekon")), WorkbookContent(key("t1UrlDuden")), WorkbookContent(key("t1Url3")), WorkbookContent(key("t1Url4"))), List(WorkbookContent(key("t1Encrypted")), WorkbookContent(key("t1NotEncrypted"))), Some(List(1, 0, 0, 1))))),
      ExerciseContainer(ElementId("phishing-t1-safer-box"), key("t1SaferTitle"), List(ContentDisplay.text(ElementId("phishing-t1-safer-task"), key("t1SaferTask")), TextInteraction(ElementId("phishing-t1-safer-answer")))),
      ExerciseContainer(ElementId("phishing-t1-certificates-lead-box"), key("t1CertificatesTitle"), List(
        ContentDisplay.text(ElementId("phishing-t1-certificates-lead"), key("t1CertificatesLead")),
        LabeledWorkbookElement.text(ElementId("phishing-t1-certificates-box"), key("t1CertificatesBox"), key("t1Certificates"), TermLabel))),
      ExerciseContainer(ElementId("phishing-t1-paypal-box"), key("t1PaypalTitle"), List(
        ContentDisplay.text(ElementId("phishing-t1-paypal-task"), key("t1PaypalTask")),
        ContentDisplay.text(ElementId("phishing-t1-paypal"), key("t1Paypal")),
        AnswerTableInteraction.editable(ElementId("phishing-t1-paypal-table"), key("t1PaypalTitle"), List(key("t1DomainName"), key("t1Owner"), key("t1ValidUntil"), key("t1Authority"), key("t1MoreInfo")), List(key("t1Certificate"))))),
      ExerciseContainer(ElementId("phishing-t1-romy-box"), key("t1RomyTitle"), List(
        ContentDisplay.text(ElementId("phishing-t1-romy-lead"), key("t1RomyLead")),
        LabeledWorkbookElement.text(ElementId("phishing-t1-scenario-box"), key("scenario"), key("t1Romy"), StoryLabel),
        ContentDisplay.text(ElementId("phishing-t1-romy-website"), key("t1RomyWebsite")),
        ContentDisplay.text(ElementId("phishing-t1-romy-certificate"), key("t1RomyCertificate")))),
      ExerciseContainer(ElementId("phishing-t1-romy-trust-box"), key("t1RomyTrustTitle"), List(
        ContentDisplay.text(ElementId("phishing-t1-romy-trust-task"), key("t1RomyTrustTask")),
        ContentDisplay.text(ElementId("phishing-t1-romy-trust"), key("t1RomyTrust")),
        TextInteraction(ElementId("phishing-t1-romy-trust-answer")))),
      ExerciseContainer(ElementId("phishing-t1-youtube-box"), key("t1YoutubeTitle"), List(
        ContentDisplay.text(ElementId("phishing-t1-youtube-lead"), key("t1YoutubeLead")),
        ContentDisplay.text(ElementId("phishing-t1-youtube-task"), key("t1YoutubeTask")),
        ContentDisplay.text(ElementId("phishing-t1-youtube"), key("t1Youtube")),
        TextInteraction(ElementId("phishing-t1-youtube-answer")))),
      LabeledWorkbookElement.text(ElementId("phishing-t1-san-box"), key("t1SanBox"), key("t1San"), TermLabel),
      ExerciseContainer(ElementId("phishing-t1-san-guess-box"), key("t1SanGuessTitle"), List(
        ContentDisplay.text(ElementId("phishing-t1-san-guess-task"), key("t1SanGuessTask")),
        ContentDisplay.text(ElementId("phishing-t1-san-guess"), key("t1SanGuess")),
        TextInteraction(ElementId("phishing-t1-san-guess-answer")))),
      ExerciseContainer(ElementId("phishing-t1-san-check-box"), key("t1SanCheckTitle"), List(
        ContentDisplay.text(ElementId("phishing-t1-san-check-task"), key("t1SanCheckTask")),
        ContentDisplay.text(ElementId("phishing-t1-san-check"), key("t1SanCheck")),
        AnswerTableInteraction(ElementId("phishing-t1-san-check-table"), key("t1SanCheckTitle"), List(key("t1Kids"), key("t1Adults"), key("t1Messenger"), key("t1PaypalPay")), List(key("mainDomain"), key("trustShort"), key("reason")), List(FixedTableCell(key("t1KidsDomain")), FixedTableCell(key("t1KidsTrust")), FixedTableCell(key("t1KidsReason"))) ::
          List.fill(3)(List(EditableTableCell(), EditableTableCell.binary(key("yes"), key("no")), EditableTableCell())), Some(key("domain"))))),
      LabeledWorkbookElement.text(ElementId("phishing-t1-caution-box"), key("t1CautionBox"), key("t1Caution"), SafetyLabel),
      ExerciseContainer(ElementId("phishing-t1-measure-box"), key("measure"), List(
        ContentDisplay.text(ElementId("phishing-t1-measure-task"), key("measureTask")),
        TextInteraction(ElementId("phishing-t1-measure-answer"))))))
  }

  private def psychology = {
    WorkbookSection.titled(ElementId("phishing-v1"), key("v1Title"), List(
      ExerciseContainer(ElementId("phishing-v1-notice-box"), key("v1NoticeTitle"), List(ContentDisplay.text(ElementId("phishing-v1-mail-lead"), key("mailLead")),
        ContentDisplay.text(ElementId("phishing-v1-notice-task"), key("v1NoticeTask")),
        ImageMarksInteraction(ElementId("phishing-v1-notice-marks"), key("v1Mail"), Some(key("suspiciousWhy"))))),
      ExerciseContainer(ElementId("phishing-v1-method-box"), key("v1MethodTitle"), List(
        ContentDisplay.text(ElementId("phishing-v1-method-lead"), key("v1MethodLead")),
        ContentDisplay.text(ElementId("phishing-v1-method-task"), key("v1MethodTask")),
        TextInteraction(ElementId("phishing-v1-method-answer")))),
      ExerciseContainer(ElementId("phishing-v1-scenarios-box"), key("v1ScenariosTitle"), List(
        ContentDisplay.text(ElementId("phishing-v1-scenarios-lead"), key("v1ScenariosLead")),
        ContentDisplay.text(ElementId("phishing-v1-scenarios-task"), key("v1ScenariosTask")),
        ContentDisplay.text(ElementId("phishing-v1-scenarios"), key("v1Scenarios")),
        TextInteraction(ElementId("phishing-v1-scenarios-answer")))),
      LabeledWorkbookElement.text(ElementId("phishing-v1-levers-box"), key("v1LeversBox"), key("v1Levers"), TermLabel),
      ExerciseContainer(ElementId("phishing-v1-analyse-box"), key("v1AnalyseTitle"), List(
        ContentDisplay.text(ElementId("phishing-v1-analyse-task"), key("v1AnalyseTask")),
        ContentDisplay.text(ElementId("phishing-v1-analyse"), key("v1Analyse")),
        AnswerTableInteraction.editable(ElementId("phishing-v1-analyse-table"), key("v1AnalyseTitle"), List(key("v1Message1"), key("v1Message2"), key("v1Message3")), List(key("v1Lever"), key("explanation")), Some(key("v1Message"))))),
      ExerciseContainer(ElementId("phishing-v1-pause-box"), key("v1PauseTitle"), List(ContentDisplay.text(ElementId("phishing-v1-pause-task"), key("v1PauseTask")), TextInteraction(ElementId("phishing-v1-pause-answer")))),
      ExerciseContainer(ElementId("phishing-v1-own-box"), key("v1OwnTitle"), List(
        ContentDisplay.text(ElementId("phishing-v1-own-task"), key("v1OwnTask")),
        ContentDisplay.text(ElementId("phishing-v1-own"), key("v1Own")),
        PhishingMailboxData.practiceMailbox(ElementId("phishing-v1-own-mailbox")),
        ContentDisplay.text(ElementId("phishing-v1-own-levers"), key("v1OwnLevers")),
        TextInteraction(ElementId("phishing-v1-own-answer")))),
      ExerciseContainer(ElementId("phishing-v1-measure-box"), key("measure"), List(
        ContentDisplay.text(ElementId("phishing-v1-measure-task"), key("measureTask")),
        TextInteraction(ElementId("phishing-v1-measure-answer"))))))
  }

  private def spearPhishing = {
    WorkbookSection.titled(ElementId("phishing-v2"), key("v2Title"), List(
      ExerciseContainer(ElementId("phishing-v2-address-box"), key("v2AddressTitle"), (List(ContentDisplay.text(ElementId("phishing-v2-mail-lead"), key("mailLead")), ContentDisplay.text(ElementId("phishing-v2-tournament-mail"), key("tournamentMail"))) ++ List(ContentDisplay.text(ElementId("phishing-v2-address-task"), key("v2AddressTask")), TextInteraction(ElementId("phishing-v2-address-answer"))))),
      LabeledWorkbookElement.text(ElementId("phishing-v2-spear-box"), key("v2SpearBox"), key("v2Spear"), TermLabel),
      ExerciseContainer(ElementId("phishing-v2-known-box"), key("v2KnownTitle"), List(
        ContentDisplay.text(ElementId("phishing-v2-known-task"), key("v2KnownTask")),
        ContentDisplay.text(ElementId("phishing-v2-known"), key("v2Known")),
        TextInteraction(ElementId("phishing-v2-known-answer")))),
      ExerciseContainer(ElementId("phishing-v2-compare-box"), key("v2CompareTitle"), List(
        ContentDisplay.text(ElementId("phishing-v2-compare-task"), key("v2CompareTask")),
        ContentDisplay.text(ElementId("phishing-v2-compare"), key("v2Compare")),
        AnswerTableInteraction.editable(ElementId("phishing-v2-compare-table"), key("v2CompareTitle"), List(key("row1Dot"), key("row2Dot"), key("row3Dot")), List(key("v2Feature"), key("v2Classic"), key("v2SpearColumn")), Some(key("nr"))))),
      LabeledWorkbookElement.text(ElementId("phishing-v2-company-box"), key("v2CompanyBox"), key("v2Company"), TermLabel),
      ExerciseContainer(ElementId("phishing-v2-danger-box"), key("v2DangerTitle"), List(ContentDisplay.text(ElementId("phishing-v2-danger-task"), key("v2DangerTask")), TextInteraction(ElementId("phishing-v2-danger-answer")))),
      ExerciseContainer(ElementId("phishing-v2-classic-box"), key("v2ClassicTitle"), List(
        ContentDisplay.text(ElementId("phishing-v2-classic-question"), key("v2ClassicQuestion")),
        ContentDisplay.text(ElementId("phishing-v2-classic-task"), key("v2ClassicTask")),
        TextInteraction(ElementId("phishing-v2-classic-answer")))),
      ExerciseContainer(ElementId("phishing-v2-measure-box"), key("measure"), List(
        ContentDisplay.text(ElementId("phishing-v2-measure-task"), key("measureTask")),
        TextInteraction(ElementId("phishing-v2-measure-answer"))))))
  }

  private def malware = {
    WorkbookSection.titled(ElementId("phishing-v3"), key("v3Title"), List(
      ExerciseContainer(ElementId("phishing-v3-request-box"), key("v3RequestTitle"), (List(ContentDisplay.text(ElementId("phishing-v3-mail-lead"), key("mailLead")), ContentDisplay.text(ElementId("phishing-v3-tournament-mail"), key("tournamentMail"))) ++ List(ContentDisplay.text(ElementId("phishing-v3-request-task"), key("v3RequestTask")), TextInteraction(ElementId("phishing-v3-request-answer"))))),
      ExerciseContainer(ElementId("phishing-v3-deviation-box"), key("v3DeviationTitle"), List(ContentDisplay.text(ElementId("phishing-v3-deviation-task"), key("v3DeviationTask")), TextInteraction(ElementId("phishing-v3-deviation-answer")))),
      ExerciseContainer(ElementId("phishing-v3-malware-lead-box"), key("v3MalwareTitle"), List(
        ContentDisplay.text(ElementId("phishing-v3-malware-lead"), key("v3MalwareLead")),
        LabeledWorkbookElement.text(ElementId("phishing-v3-malware-box"), key("v3MalwareBox"), key("v3Malware"), TermLabel))),
      ExerciseContainer(ElementId("phishing-v3-risk-box"), key("v3RiskTitle"), List(
        ContentDisplay.text(ElementId("phishing-v3-risk-task"), key("v3RiskTask")),
        ContentDisplay.text(ElementId("phishing-v3-risk"), key("v3Risk")),
        AnswerTableInteraction(ElementId("phishing-v3-risk-table"), key("v3RiskTitle"), List(key("v3FileJpg"), key("v3FileExe"), key("v3FileZip"), key("v3FileDocx"), key("v3FileDocm"), key("v3FilePdf")), List(key("v3Risky"), key("v3HowToTell")), List(false, true, true, false, true, false).map(risky =>
          List(EditableTableCell.binary(key("checkMark"), key("crossMark"), Some(risky)), EditableTableCell())), Some(key("v3FileName"))))),
      ExerciseContainer(ElementId("phishing-v3-types-box"), key("v3TypesTitle"), List(
        ContentDisplay.text(ElementId("phishing-v3-types-task"), key("v3TypesTask")),
        ContentDisplay.text(ElementId("phishing-v3-types"), key("v3Types")),
        AnswerTableInteraction(ElementId("phishing-v3-malware-types"), key("v3TypesTitle"),
        List("v3Jamal", "v3Frida", "v3Chris").map(key), List(key("v3MalwareType")),
        List("adware", "ransomware", "spyware").map(kind => List(EditableTableCell.choice(malwareKinds.map(key), Some(key(kind))))),
        Some(key("v3Observation"))))),
      ExerciseContainer(ElementId("phishing-v3-difference-box"), key("v3DifferenceTitle"), List(
        ContentDisplay.text(ElementId("phishing-v3-difference-task"), key("v3DifferenceTask")),
        ContentDisplay.text(ElementId("phishing-v3-difference"), key("v3Difference")),
        TextInteraction(ElementId("phishing-v3-difference-answer")))),
      ExerciseContainer(ElementId("phishing-v3-visit-box"), key("v3VisitTitle"), List(ContentDisplay.text(ElementId("phishing-v3-visit-task"), key("v3VisitTask")), TextInteraction(ElementId("phishing-v3-visit-answer")))),
      ExerciseContainer(ElementId("phishing-v3-measure-box"), key("measure"), List(
        ContentDisplay.text(ElementId("phishing-v3-measure-task"), key("measureTask")),
        TextInteraction(ElementId("phishing-v3-measure-answer"))))))
  }

  private def espionage = {
    WorkbookSection.titled(ElementId("phishing-v4"), key("v4Title"), List(
      ExerciseContainer(ElementId("phishing-v4-research-box"), key("v4ResearchTitle"), List(
        ContentDisplay.text(ElementId("phishing-v4-lead"), key("v4Lead")),
        ContentDisplay.text(ElementId("phishing-v4-tagesschau"), key("v4Tagesschau")),
        ContentDisplay.text(ElementId("phishing-v4-zeit"), key("v4Zeit")),
        ContentDisplay.text(ElementId("phishing-v4-taz"), key("v4Taz")),
        ContentDisplay.text(ElementId("phishing-v4-research-task"), key("v4ResearchTask")),
        ContentDisplay.text(ElementId("phishing-v4-research"), key("v4Research")),
        TextInteraction(ElementId("phishing-v4-research-answer")))),
      ExerciseContainer(ElementId("phishing-v4-properties-box"), key("v4PropertiesTitle"), List(
        ContentDisplay.text(ElementId("phishing-v4-bsi-lead"), key("v4BsiLead")),
        ContentDisplay.text(ElementId("phishing-v4-bsi-message1"), key("v4BsiMessage1")),
        ContentDisplay.text(ElementId("phishing-v4-bsi-message2"), key("v4BsiMessage2")),
        ContentDisplay.text(ElementId("phishing-v4-bsi-source"), key("v4BsiSource")),
        ContentDisplay.text(ElementId("phishing-v4-properties-task"), key("v4PropertiesTask")),
        AnswerTableInteraction.editable(ElementId("phishing-v4-properties-table"), key("v4PropertiesTitle"), List(key("v4Message1"), key("v4Message2")), List(key("row1Dot"), key("row2Dot"), key("row3Dot")), Some(key("v1Message"))))),
      ExerciseContainer(ElementId("phishing-v4-politician-box"), key("v4PoliticianTitle"), List(
        ContentDisplay.text(ElementId("phishing-v4-debate-lead"), key("v4DebateLead")),
        ContentDisplay.text(ElementId("phishing-v4-lindholz"), key("v4Lindholz")),
        ContentDisplay.text(ElementId("phishing-v4-quote"), key("v4Quote")),
        ContentDisplay.text(ElementId("phishing-v4-politician-task"), key("v4PoliticianTask")),
        TextInteraction(ElementId("phishing-v4-politician-answer")))),
      ExerciseContainer(ElementId("phishing-v4-discuss-box"), key("v4DiscussTitle"), List(
        ContentDisplay.text(ElementId("phishing-v4-discuss-task"), key("v4DiscussTask")),
        AnswerTableInteraction.editable(ElementId("phishing-v4-discuss-table"), key("v4DiscussTitle"), (1 to 3).map(i => key(s"row$i")), List(key("v4Pro"), key("v4Contra")), Some(key("nr"))),
        ContentDisplay.text(ElementId("phishing-v4-discuss-hint"), key("v4DiscussHint")))),
      ExerciseContainer(ElementId("phishing-v4-position-box"), key("v4PositionTitle"), List(ContentDisplay.text(ElementId("phishing-v4-position-task"), key("v4PositionTask")), TextInteraction(ElementId("phishing-v4-position-answer"))))))
  }

  private def unmasking = {
    WorkbookSection.titled(ElementId("phishing-s5"), key("s5Title"), List(
      ExerciseContainer(ElementId("phishing-s5-again-box"), key("mailboxAgainTitle"), List(
        ContentDisplay.text(ElementId("phishing-s5-lead"), key("s5Lead")),
        ContentDisplay.text(ElementId("phishing-s5-again-task"), key("mailboxAgainTask")),
        ContentDisplay.text(ElementId("phishing-s5-mailbox-steps"), key("mailboxSteps")),
        PhishingMailboxData.mailbox(ElementId("phishing-s5-mailbox")),
        ContentDisplay.text(ElementId("phishing-s5-mailbox-count"), key("mailboxCount")),
        TextInteraction(ElementId("phishing-s5-again-count-answer")))),
      ExerciseContainer(ElementId("phishing-s5-compare-box"), key("s5CompareTitle"), List(
        ContentDisplay.text(ElementId("phishing-s5-compare-task"), key("s5CompareTask")),
        ContentDisplay.text(ElementId("phishing-s5-compare"), key("s5Compare")),
        AnswerTableInteraction.editable(ElementId("phishing-s5-compare-table"), key("s5CompareTitle"), List(key("s5Correct")), List(key("s5Attempt1"), key("s5Attempt2"), key("s5Attempt3"))),
        TextInteraction(ElementId("phishing-s5-compare-answer")))),
      ExerciseContainer(ElementId("phishing-s5-revisit-box"), key("s5RevisitTitle"), List(
        ContentDisplay.text(ElementId("phishing-s5-revisit-task"), key("s5RevisitTask")),
        ContentDisplay.text(ElementId("phishing-s5-revisit"), key("s5Revisit")),
        TextInteraction(ElementId("phishing-s5-revisit-answer")))),
      LabeledWorkbookElement.text(ElementId("phishing-s5-caution-box"), key("s5CautionBox"), key("s5Caution"), SafetyLabel),
      ExerciseContainer(ElementId("phishing-s5-contact-lead-box"), key("s5ContactTitle"), List(
        ContentDisplay.text(ElementId("phishing-s5-contact-lead"), key("s5ContactLead")),
        LabeledWorkbookElement.text(ElementId("phishing-s5-contact-box"), key("s5ContactBox"), key("s5Contact"), TermLabel))),
      ExerciseContainer(ElementId("phishing-s5-actions-box"), key("s5ActionsTitle"), List(ContentDisplay.text(ElementId("phishing-s5-actions-task"), key("s5ActionsTask")), TextInteraction(ElementId("phishing-s5-actions-answer")))),
      ExerciseContainer(ElementId("phishing-s5-strategy-box"), key("s5StrategyTitle"), List(ContentDisplay.text(ElementId("phishing-s5-strategy-task"), key("s5StrategyTask")), TextInteraction(ElementId("phishing-s5-strategy-answer"))))))
  }

  private def checklist = {
    WorkbookSection.titled(ElementId("phishing-s6"), key("s6Title"), List(
      LabeledWorkbookElement.text(ElementId("phishing-s6-scenario-box"), key("scenario"), key("s6Grandma"), StoryLabel),
      ExerciseContainer(ElementId("phishing-s6-features-box"), key("s6FeaturesTitle"), List(
        ContentDisplay.text(ElementId("phishing-s6-features-task"), key("s6FeaturesTask")),
        ImageMarksInteraction(ElementId("phishing-s6-features-marks"), key("s6GrandmaMail"), Some(key("suspiciousWhy"))))),
      ExerciseContainer(ElementId("phishing-s6-reactions-box"), key("s6ReactionsTitle"), List(
        ContentDisplay.text(ElementId("phishing-s6-reactions-task"), key("s6ReactionsTask")),
        ContentDisplay.text(ElementId("phishing-s6-reactions"), key("s6Reactions")),
        TextInteraction(ElementId("phishing-s6-reactions-answer")))),
      ExerciseContainer(ElementId("phishing-s6-ignorance-box"), key("s6IgnoranceTitle"), List(
        ContentDisplay.text(ElementId("phishing-s6-ignorance-lead"), key("s6IgnoranceLead")),
        ContentDisplay.text(ElementId("phishing-s6-ignorance-task"), key("s6IgnoranceTask")),
        TextInteraction(ElementId("phishing-s6-ignorance-answer")))),
      ExerciseContainer(ElementId("phishing-s6-flyer-box"), key("s6FlyerTitle"), List(
        ContentDisplay.text(ElementId("phishing-s6-knowledge"), key("s6Knowledge")),
        ContentDisplay.text(ElementId("phishing-s6-flyer-task"), key("s6FlyerTask")),
        ContentDisplay.text(ElementId("phishing-s6-flyer"), key("s6Flyer")))),
      ExerciseContainer(ElementId("phishing-s6-template-box"), key("s6TemplateTitle"), List(
        ContentDisplay.text(ElementId("phishing-s6-careful"), key("s6Careful")),
        TextInteraction(ElementId("phishing-s6-careful-answer")),
        AnswerTableInteraction.editable(ElementId("phishing-s6-check-table"), key("s6CheckTitle"), (1 to 5).map(i => key(s"row$i")), List(key("s6Measure"), key("s6Description"), key("s6Reason")), Some(key("nr"))),
        ContentDisplay.text(ElementId("phishing-s6-unsure"), key("s6Unsure")),
        TextInteraction(ElementId("phishing-s6-unsure-answer"))))))
  }
}

object CreatePhishingWorkbook {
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

  /** The features to match in the e-mail picture, and the box each points to. */
  private val features = List("featureImpersonal", "featureSender", "featureLinks", "featureData", "featurePressure", "featureSpelling")
  private val featureBoxes = List(1, 0, 3, 5, 4, 2)
}
