package it.evadid.workbook.interactions.mailbox

import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.elements.display.MailSortingSolution

import it.evadid.workbook.abstractions.InteractionFormat.MailboxFormat
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import it.evadid.workbook.abstractions.grading.{GradingImportance, Verdict, WorkbookInteractionGrader}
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
  private val start = MailboxState.initial(Seq(mail, other))

  private def replay(events: MailboxEvent*) = events.foldLeft(start)(_.withEvent(_))

  test("folders follow the chain of move events and stay exclusive") {
    for (from <- MailFolder.sortingTargets :+ MailFolder.INBOX; to <- MailFolder.values.toSeq if to != MailFolder.SENT) {
      val moved = replay(MoveMailEvent("1", from, at), MoveMailEvent("1", to, at))
      assertEquals(moved.folderOf("1"), to)
      assertEquals(moved.mailsByFolder.values.flatten.count(_.id == "1"), 1)
      assertEquals(moved.allMails.map(_.id), Seq("1", "2"))
    }
    assertEquals(start.mailsIn(MailFolder.INBOX), Seq(mail, other))
  }

  test("opening records a message as opened unless it is already shown and read") {
    val opened = start.opened("1", shown = false, at)
    assertEquals(opened.mailEvents, Seq(OpenMailEvent("1", at)))
    assertEquals(opened.opened("1", shown = true, at), opened, "shown and read")
    assertEquals(opened.opened("1", shown = false, at).mailEvents.size, 2, "opened again from the list")
    val unread = opened.withEvent(MarkMailUnreadEvent("1", at))
    assertEquals(unread.opened("1", shown = true, at).mailEvents.size, 3, "shown but marked unread")
  }

  test("pointing at the same link continues its check; another link starts a new one") {
    val later = at.plusSeconds(1)
    val started = HoveredOverLinkInMailEvent.pointingAt(None, "1", "https://a", at)
    assertEquals(HoveredOverLinkInMailEvent.pointingAt(Some(started), "1", "https://a", later), started)
    assertEquals(HoveredOverLinkInMailEvent.pointingAt(Some(started), "1", "https://b", later), HoveredOverLinkInMailEvent("1", "https://b", later))
    assertEquals(HoveredOverLinkInMailEvent.pointingAt(Some(started), "2", "https://a", later), HoveredOverLinkInMailEvent("2", "https://a", later))
  }

  test("events that do not apply are not recorded") {
    assertEquals(replay(MoveMailEvent("missing", MailFolder.TRASH, at)), start)
    assertEquals(replay(MoveMailEvent("1", MailFolder.INBOX, at)), start, "moving into the current folder")
    assertEquals(replay(MoveMailEvent("1", MailFolder.SENT, at)), start, "only sending fills Sent")
    assertEquals(replay(MarkMailUnreadEvent("1", at)), start, "an unread mail cannot become unread")
    assertEquals(replay(OpenedAttachmentEvent("1", "invoice.pdf", at)), start, "mail 1 has no attachment")
    assertEquals(replay(ClickedOnLinkInMailEvent("missing", "https://example.invalid", at)), start)
  }

  test("opening marks read, marking unread reverts it and every action stays in the chain") {
    val events = Seq(OpenMailEvent("2", at), ClickedOnLinkInMailEvent("2", "https://bank.example.invalid", at),
      OpenedAttachmentEvent("2", "invoice.pdf", at), MarkMailUnreadEvent("2", at), OpenMailEvent("1", at))
    val state = replay(events *)
    assertEquals(state.mailEvents, events)
    assertEquals(state.unreadMails, Set(other))
    assert(state.isRead(mail))
    assertEquals(replay(events.take(3) *).unreadMails, Set(mail))
  }

  test("a click counts as checked only after a hover over the same destination in the same mail") {
    val bank = "https://bank.example.invalid"

    def click(id: String, to: String) = ClickedOnLinkInMailEvent(id, to, at)

    val state = replay(click("1", bank), HoveredOverLinkInMailEvent("1", bank, at), click("1", bank),
      click("1", "https://other.invalid"), click("2", bank))
    assertEquals(state.uncheckedLinkClicks, Seq(click("1", bank), click("1", "https://other.invalid"), click("2", bank)))
    assertEquals(state.mailEvents.count(_.isInstanceOf[HoveredOverLinkInMailEvent]), 1)
    assertEquals(replay(HoveredOverLinkInMailEvent("missing", bank, at)), start)
  }

  test("grading replays the events and uses final placement; sent mail has no expected answer") {
    assertEquals(start.sortingResult, MailSortingResult(2, 0, 0))
    assert(!MailboxState.initial(Nil).sortingResult.passed)
    val wrong = replay(MoveMailEvent("1", MailFolder.ARCHIVE, at), MoveMailEvent("2", MailFolder.MARKED, at))
    assert(wrong.sortingResult.completed);
    assert(!wrong.sortingResult.passed)
    val right = wrong.withEvent(MoveMailEvent("1", MailFolder.TRASH, at))
    assertEquals(right.sortingResult, MailSortingResult(2, 2, 2))
    assert(right.sortingResult.passed)
    assert(!right.withEvent(MoveMailEvent("1", MailFolder.INBOX, at)).sortingResult.completed)
    val sent = right.send(MailDraft("a@b.com", "s", "b"), "new", "me@example.com", at).toOption.get
    assertEquals(sent.sortingResult, right.sortingResult)
  }

  test("validation rejects duplicate IDs, invalid answer folders and events that do not apply") {
    intercept[IllegalArgumentException](MailboxState.initial(Seq(mail, mail)))
    intercept[IllegalArgumentException](MailboxState.initial(Seq(mail.copy(expectedFolder = Some(MailFolder.INBOX)))))
    intercept[IllegalArgumentException](MailboxState.initial(Seq(mail.copy(expectedFolder = Some(MailFolder.SENT)))))
    intercept[IllegalArgumentException](start.copy(mailEvents = Seq(MoveMailEvent("missing", MailFolder.TRASH, at))).validate())
    intercept[IllegalArgumentException](MailboxInteraction(ElementId("mailbox"), Seq(mail), "me@x.org").validateState(
      MailboxState(Seq(mail), Seq(MarkMailUnreadEvent("1", at)))))
    replay(OpenMailEvent("1", at), MoveMailEvent("1", MailFolder.ARCHIVE, at)).validate()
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
    val m = sent.mailById("new").get
    assertEquals(sent.folderOf("new"), MailFolder.SENT);
    assertEquals(m.subject, MailText.Written("subject"))
    assertEquals(m.recipients, List("a@b.com", "c@d.org"));
    assert(!m.bodyHtml);
    assert(sent.isRead(m))
    assertEquals(sent.mails, start.mails, "sent messages live in the event chain")
    assertEquals(sent.mailEvents.map(_.timestamp), Seq(at))
  }

  test("the saved state is the event chain and round-trips through the format codec") {
    val state = replay(OpenMailEvent("2", at), MoveMailEvent("2", MailFolder.ARCHIVE, at),
      HoveredOverLinkInMailEvent("2", "https://bank.example.invalid", at),
      ClickedOnLinkInMailEvent("2", "https://bank.example.invalid", at)).send(MailDraft("a@b.com", "s", "b"), "new", "me@x.org", at).toOption.get
    val json = MailboxFormat.stateSerializer.serialize(state)
    assertEquals(MailboxFormat.stateSerializer.deserialize(json), state)
    val events = ujson.read(json)("mailEvents").arr
    assertEquals(events.map(_("$type").str).toSeq, Seq("OpenMailEvent", "MoveMailEvent", "HoveredOverLinkInMailEvent",
      "ClickedOnLinkInMailEvent", "SendMailEvent"))
    assertEquals(events(1)("movedTo").str, "archive")
    assertEquals(events(0)("timestamp").str, "2026-11-28T12:00:00.123456789Z")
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

  test("states saved before mail texts had entries still load, with their texts as written") {
    val legacy = """{"mails":[{"id":"1","sender":"s@example.com","senderName":"Sender","subject":"Subject","body":"Body",""" +
      """"attachment":null,"timestamp":"date","expectedFolder":"trash"}],"mailEvents":[]}"""
    assertEquals(MailboxFormat.stateSerializer.deserialize(legacy).mails.map(_.subject), Seq(MailText.Written("Subject")))
  }

  test("the sorting solution lists each expected folder in mailbox order with its mails; unexpected mails are left out") {
    val unsorted = mail.copy(id = "3", expectedFolder = None)
    val solution = MailSortingSolution(ElementId("solution"), Seq(mail, unsorted, other))
    assertEquals(solution.byFolder, Seq(MailFolder.MARKED -> Seq(other), MailFolder.TRASH -> Seq(mail)))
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
    val exercise = MailboxInteraction(ElementId("sorting"), Seq(mail, other), "me@x.org")
    assertEquals(exercise.gradingElements.map(_.importance), Seq(GradingImportance.REQUIRED_TEST, GradingImportance.OPTIONAL_TEST))
    assertEquals(MailboxInteraction(ElementId("practice"), Seq(mail.copy(expectedFolder = None)), "me@x.org", allowCompose = true).gradingElements, Nil)
    val codecs = WorkbookInteractionGrader.registry.all.map(_.persistedName)
    assert(codecs.contains("MailSortingGrader") && codecs.contains("MailLinkCheckGrader"), codecs.toString)
  }

  test("graders report the sorting and unchecked link clicks; wrong parts are the misplaced exercise messages") {
    val exercise = MailboxInteraction(ElementId("sorting"), Seq(mail, other), "me@x.org")
    val List(sorting, links) = exercise.gradingElements.toList: @unchecked

    def grade(state: MailboxState) = Future.sequence(exercise.gradingElements.map(
      _.resultFor(state, TestExecutionContext())))

    val half = replay(MoveMailEvent("1", MailFolder.TRASH, at), MoveMailEvent("2", MailFolder.ARCHIVE, at),
      ClickedOnLinkInMailEvent("1", "https://bank.example.invalid", at))
    val right = half.withEvent(MoveMailEvent("2", MailFolder.MARKED, at))
    assertEquals(exercise.wrongParts(half), Set(1))
    assertEquals(exercise.wrongParts(start), Set.empty[Int], "unsorted messages are no mistakes")
    assertEquals(sorting.persistedName, "MailSortingGrader");
    assertEquals(links.persistedName, "MailLinkCheckGrader")
    for (unsorted <- grade(start); partial <- grade(half); passed <- grade(right)) yield {
      assertEquals(unsorted.flatMap(_.verdict), Seq(Verdict.Incorrect, Verdict.Correct))
      assertEquals(unsorted.head.additionalData, Some(MailboxGradingInfo(MailSortingResult(2, 0, 0), 0)))
      assertEquals(partial.flatMap(_.verdict), Seq(Verdict.PartiallyCorrect, Verdict.Incorrect))
      assertEquals(passed.head.verdict, Some(Verdict.Correct))
    }
  }
}
