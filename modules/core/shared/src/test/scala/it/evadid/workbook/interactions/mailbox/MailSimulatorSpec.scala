package it.evadid.workbook.interactions.mailbox

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.abstractions.InteractionFormat.MailboxFormat
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import it.evadid.workbook.abstractions.grading.{GradingEvidence, GradingImportance, Verdict, WorkbookInteractionGrader}
import it.evadid.workbook.history.InteractionState
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.core.datastructures.language.LanguageMapContentId
import munit.FunSuite
import it.evadid.workbook.support.TestExecutionContext
import scala.concurrent.{ExecutionContext, Future}

import java.time.Instant
import it.evadid.core.util.error.SerializedException

class MailSimulatorSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val at = Instant.parse("2026-11-28T12:00:00.123456789Z")
  private val mail = Mail("1", "sender@example.com", MailText.Written("Sender"), MailText.Written("Subject"), MailText.Written("Body"), None, "date",
    expectedFolder = Some(MailFolder.TRASH))
  private val other = mail.copy(id = "2", attachment = Some("invoice.pdf"), expectedFolder = Some(MailFolder.MARKED))
  private val exercise = MailboxInteraction(ElementId("sorting"), Seq(mail, other), "me@x.org")
  private val start = exercise.mailbox(exercise.defaultValue)
  private val bank = MailLink("1", "https://bank.example.invalid")

  test("folders are exclusive; moving a mail back and marking it unread give the untouched answer again") {
    for (from <- MailFolder.sortingTargets :+ MailFolder.INBOX; to <- MailFolder.values.toSeq if to != MailFolder.SENT) {
      val moved = start.moved("1", from).moved("1", to)
      assertEquals(moved.folderOf("1"), to)
      assertEquals(moved.mailsByFolder.values.flatten.count(_.id == "1"), 1)
      assertEquals(moved.allMails.map(_.id), Seq("1", "2"))
      assertEquals(moved.moved("1", MailFolder.INBOX), start)
    }
    val opened = start.opened("1")
    assert(opened.isRead(mail) && !opened.isRead(other))
    assertEquals(opened.markedUnread("1"), start)
    val sentBefore = Mailbox(Seq(mail.copy(initialFolder = MailFolder.SENT, expectedFolder = None)), MailboxState.initial(Seq(mail.copy(initialFolder = MailFolder.SENT))))
    assert(sentBefore.isRead(sentBefore.mails.head), "a mail that starts as sent is read")
  }

  test("changes that do not apply change nothing") {
    assertEquals(start.moved("missing", MailFolder.TRASH), start)
    assertEquals(start.moved("1", MailFolder.SENT), start, "only sending fills Sent")
    assertEquals(start.opened("missing"), start)
    assertEquals(start.attachmentOpened("1"), start, "mail 1 has no attachment")
    assertEquals(start.linkFollowed(bank.copy(mailId = "missing")).linkChecked(bank.copy(mailId = "missing")), start)
    assertEquals(start.attachmentOpened("2").state.openedAttachments, Set("2"))
  }

  test("a click counts as checked only after a check of the same destination in the same mail") {
    val (elsewhere, otherMail) = (bank.copy(destination = "https://other.invalid"), bank.copy(mailId = "2"))
    assertEquals(start.linkChecked(bank).linkFollowed(bank).state.uncheckedLinks, Set.empty[MailLink])
    assertEquals(start.linkFollowed(bank).linkChecked(bank).linkFollowed(bank).linkFollowed(elsewhere).linkFollowed(otherMail).state.uncheckedLinks,
      Set(bank, elsewhere, otherMail), "a later check does not undo an unchecked click")
  }

  test("grading uses the final placement; sent mail has no expected answer") {
    assertEquals(start.sortingResult, MailSortingResult(2, 0, 0))
    assert(!Mailbox(Nil, MailboxState.initial(Nil)).sortingResult.passed)
    val wrong = start.moved("1", MailFolder.ARCHIVE).moved("2", MailFolder.MARKED)
    assert(wrong.sortingResult.completed && !wrong.sortingResult.passed)
    val right = wrong.moved("1", MailFolder.TRASH)
    assertEquals(right.sortingResult, MailSortingResult(2, 2, 2))
    assert(right.sortingResult.passed)
    assert(!right.moved("1", MailFolder.INBOX).sortingResult.completed)
    assertEquals(right.send(MailDraft("a@b.com", "s", "b"), "new", "me@example.com", at).map(_.sortingResult), Right(right.sortingResult))
  }

  test("validation rejects duplicate IDs, invalid answer folders and answers that do not fit the mails") {
    for (mails <- Seq(Seq(mail, mail), Seq(mail.copy(expectedFolder = Some(MailFolder.INBOX))), Seq(mail.copy(expectedFolder = Some(MailFolder.SENT)))))
      intercept[IllegalArgumentException](exercise.copy(mails = mails))
    val state = start.state
    val sent = mail.copy(initialFolder = MailFolder.SENT, expectedFolder = None)
    for (foreign <- Seq(state.copy(movedTo = Map("missing" -> MailFolder.TRASH)), state.copy(movedTo = Map("1" -> MailFolder.INBOX)),
      state.copy(movedTo = Map("1" -> MailFolder.SENT)), state.copy(read = Set("missing")), state.copy(sent = Seq(sent)),
      state.copy(sent = Seq(other.copy(id = "3"))), state.copy(checkedLinks = Set(bank.copy(mailId = "missing"))), state.copy(openedAttachments = Set("1"))))
      intercept[IllegalArgumentException](exercise.validateState(foreign))
    exercise.validateState(start.opened("1").moved("1", MailFolder.ARCHIVE).linkFollowed(bank).attachmentOpened("2").state)
  }

  test("draft validation catches missing and malformed inputs") {
    for (to <- List("", "abc", "a@b", "a@b.com,", "a@b.com;invalid", "a@b.com\nX", "Name <a@b.com>"))
      assertEquals(MailDraft(to, "subject", "body").validationError, Some(MailDraftError.InvalidRecipient))
    assertEquals(MailDraft("a@b.com", " ", "body").validationError, Some(MailDraftError.MissingSubject))
    assertEquals(MailDraft("a@b.com", "subject", " ").validationError, Some(MailDraftError.MissingBody))
    assertEquals(MailDraft("opa.jürgen@gmail.com; a@b.com", "s", "b").validationError, None)
  }

  test("sending validates, records a local read plain-text message and prevents ID reuse") {
    assertEquals(start.send(MailDraft(), "new", "me@example.com", at), Left(MailDraftError.InvalidRecipient))
    val d = MailDraft("a@b.com, c@d.org", " subject ", "<script>plain text</script>")
    assertEquals(start.send(d, "1", "me@example.com", at), Left(MailDraftError.DuplicateId))
    assertEquals(start.send(d, " ", "me@example.com", at), Left(MailDraftError.DuplicateId))
    val sent = start.send(d, "new", "me@example.com", at).toOption.get
    exercise.validateState(sent.state)
    val m = sent.mailById("new").get
    assertEquals(sent.folderOf("new"), MailFolder.SENT);
    assertEquals(m.subject, MailText.Written("subject"))
    assertEquals(m.recipients, List("a@b.com", "c@d.org"));
    assert(!m.bodyHtml);
    assert(sent.isRead(m))
    assertEquals(sent.allMails, Seq(mail, other, m))
  }

  test("the saved answer holds what was done, without the task's mails; equal answers are written alike") {
    val links = Seq(bank, bank.copy(mailId = "2"))
    val state = links.foldLeft(start.opened("2").moved("2", MailFolder.ARCHIVE))((box, link) => box.linkChecked(link).linkFollowed(link))
      .attachmentOpened("2").send(MailDraft("a@b.com", "s", "b"), "new", "me@x.org", at).toOption.get.state
    val json = MailboxFormat.stateSerializer.serialize(state)
    assertEquals(MailboxFormat.stateSerializer.deserialize(json), state)
    assertEquals(ujson.read(json)("movedTo"), ujson.Obj("2" -> "archive"))
    assertEquals(ujson.read(json).obj.keySet.toSet, Set("movedTo", "read", "sent", "checkedLinks", "linkClicks", "openedAttachments"))
    assertEquals(MailboxFormat.stateSerializer.serialize(state.copy(checkedLinks = links.reverse.toSet)), json)
    intercept[Exception](MailboxFormat.stateSerializer.deserialize("""{"mails":[],"mailEvents":[]}"""))
    intercept[Exception](upickle.default.read[MailFolder](ujson.Str("Papierkorb")))
  }

  test("written mail texts stay plain strings, entries name their language-map entry") {
    assertEquals(upickle.default.write[MailText](MailText.Written("Hi")), "\"Hi\"")
    val entry = MailText.Entry(LanguageMapContentId("mails/hiSubject"))
    assertEquals(upickle.default.read[MailText](upickle.default.write[MailText](entry)), entry)
    assertEquals(upickle.default.read[MailText]("\"Hi\""), MailText.Written("Hi"))
    val texts = mail.copy(subject = entry).textsWith(id => s"<${id.fullId}>")
    assertEquals(texts, MailTexts("Sender", "<mails/hisubject>", "Body"))
  }

  test("the solution puts each exercise mail under its expected folder only, folders in the mailbox's order") {
    val unsorted = mail.copy(id = "3", expectedFolder = None)
    val solution = MailboxInteraction(ElementId("box"), Seq(mail, unsorted, other), "me@example.com").solution
    assertEquals(solution, Seq(MailFolder.MARKED -> Seq(other), MailFolder.TRASH -> Seq(mail)))
  }

  test("reply and forward preserve context without repeating subject prefixes") {
    val attached = mail.copy(attachment = Some("invoice.pdf.exe"))
    val reply = MailDraft.reply(attached, MailTexts("Sender", "Re: Hello", "Body"), "quoted")
    assertEquals(reply.to, attached.sender);
    assertEquals(reply.subject, "Re: Hello")
    assertEquals(reply.attachment, None);
    assert(reply.body.contains("quoted"))
    val forward = MailDraft.forward(attached, MailTexts("Sender", "Fwd: Hello", "Body"), "quoted")
    assertEquals(forward.to, "");
    assertEquals(forward.subject, "Fwd: Hello")
    assertEquals(forward.attachment, attached.attachment)
  }

  test("registered workbook JSON serialization retains the mails and configuration") {
    val elements = List(MailboxInteraction(ElementId("sorting"), Seq(mail, other), "a@b.com"),
      MailboxInteraction(ElementId("practice"), Nil, "c@d.com", allowCompose = true, imageDirectory = Some("phishing/pics/")))
    for (element <- elements)
      assertEquals(WorkbookElementFactory.serializerRefBasedJson.deserialize(WorkbookElementFactory.serializerRefBasedJson.serialize(element)), element)
    assert(WorkbookElementFactory.parse(WorkbookElementSerializable(ElementId("mail"), "MailboxInteraction", Map.empty)).isInstanceOf[it.evadid.workbook.elements.display.UnreadableElement])
  }

  test("only a mailbox with exercise messages is graded: sorting is required, checking links is optional") {
    assertEquals(exercise.gradingElements.map(_.importance), Seq(GradingImportance.REQUIRED_TEST, GradingImportance.OPTIONAL_TEST))
    assertEquals(MailboxInteraction(ElementId("practice"), Seq(mail.copy(expectedFolder = None)), "me@x.org", allowCompose = true).gradingElements, Nil)
    val codecs = WorkbookInteractionGrader.registry.all.map(_.persistedName)
    assert(codecs.contains("MailSortingGrader") && codecs.contains("MailLinkCheckGrader"), codecs.toString)
  }

  test("graders report the sorting and the links ever followed unchecked; wrong parts are the misplaced exercise messages") {
    def grade(mailbox: Mailbox, earlier: Mailbox*) = Future.sequence(exercise.gradingElements.map(_.resultFor(mailbox.state, TestExecutionContext(),
      GradingEvidence(earlier.map(box => InteractionState(box.state, UpdateImportance.MAJOR, at))))))

    val half = start.moved("1", MailFolder.TRASH).moved("2", MailFolder.ARCHIVE).linkFollowed(bank)
    val right = start.moved("1", MailFolder.TRASH).moved("2", MailFolder.MARKED)
    assertEquals(exercise.wrongParts(half.state), Set(1))
    assertEquals(exercise.wrongParts(start.state), Set.empty[Int], "unsorted messages are no mistakes")
    assertEquals(exercise.gradingElements.map(_.persistedName), Seq("MailSortingGrader", "MailLinkCheckGrader"))
    for (unsorted <- grade(start); partial <- grade(half); passed <- grade(right); takenBack <- grade(right, half)) yield {
      assertEquals(unsorted.flatMap(_.verdict), Seq(Verdict.Incorrect, Verdict.Correct))
      assertEquals(unsorted.flatMap(_.additionalData), Seq(MailboxGradingInfo.Sorting(MailSortingResult(2, 0, 0)), MailboxGradingInfo.UncheckedLinks(0)))
      assertEquals(partial.flatMap(_.verdict), Seq(Verdict.PartiallyCorrect, Verdict.Incorrect))
      assertEquals(passed.flatMap(_.verdict), Seq(Verdict.Correct, Verdict.Correct))
      assertEquals(takenBack.flatMap(_.verdict), Seq(Verdict.Correct, Verdict.Incorrect), "taking an answer back does not undo its click")
    }
  }
}
