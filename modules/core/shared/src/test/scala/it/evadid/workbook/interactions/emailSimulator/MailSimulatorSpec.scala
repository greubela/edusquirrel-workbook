package it.evadid.workbook.interactions.emailSimulator

import it.evadid.workbook.abstractions.InteractionFormat.MailEditorFormat
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import munit.FunSuite

import java.time.Instant

class MailSimulatorSpec extends FunSuite {
  private val at = Instant.parse("2026-11-28T12:00:00.123456789Z")
  private val mail = Mail("1", "sender@example.com", "Sender", "Subject", "Body", None, "date",
    expectedFolder = Some(MailFolder.TRASH))
  private val other = mail.copy(id = "2", attachment = Some("invoice.pdf"), expectedFolder = Some(MailFolder.MARKED))
  private val start = MailEditorState.initial(Seq(mail, other))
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
    val state = replay(events*)
    assertEquals(state.mailEvents, events)
    assertEquals(state.unreadMails, Set(other))
    assert(state.isRead(mail))
    assertEquals(replay(events.take(3)*).unreadMails, Set(mail))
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
    assert(!MailEditorState.initial(Nil).sortingResult.passed)
    val wrong = replay(MoveMailEvent("1", MailFolder.ARCHIVE, at), MoveMailEvent("2", MailFolder.MARKED, at))
    assert(wrong.sortingResult.completed); assert(!wrong.sortingResult.passed)
    val right = wrong.withEvent(MoveMailEvent("1", MailFolder.TRASH, at))
    assertEquals(right.sortingResult, MailSortingResult(2, 2, 2))
    assert(right.sortingResult.passed)
    assert(!right.withEvent(MoveMailEvent("1", MailFolder.INBOX, at)).sortingResult.completed)
    val sent = right.send(MailDraft("a@b.com", "s", "b"), "new", "me@example.com", at).toOption.get
    assertEquals(sent.sortingResult, right.sortingResult)
  }

  test("validation rejects duplicate IDs, invalid answer folders and events that do not apply") {
    intercept[IllegalArgumentException](MailEditorState.initial(Seq(mail, mail)))
    intercept[IllegalArgumentException](MailEditorState.initial(Seq(mail.copy(expectedFolder = Some(MailFolder.INBOX)))))
    intercept[IllegalArgumentException](MailEditorState.initial(Seq(mail.copy(expectedFolder = Some(MailFolder.SENT)))))
    intercept[IllegalArgumentException](start.copy(mailEvents = Seq(MoveMailEvent("missing", MailFolder.TRASH, at))).validate())
    intercept[IllegalArgumentException](MailEditor("editor", Seq(mail)).validateState(
      MailEditorState(Seq(mail), Seq(MarkMailUnreadEvent("1", at)))))
    replay(OpenMailEvent("1", at), MoveMailEvent("1", MailFolder.ARCHIVE, at)).validate()
  }

  test("draft validation catches missing and malformed inputs") {
    for (to <- List("", "abc", "a@b", "a@b.com,", "a@b.com;invalid", "a@b.com\nX", "Name <a@b.com>"))
      assertEquals(MailDraft(to, "subject", "body").validationError, Some("invalidRecipient"))
    assertEquals(MailDraft("a@b.com", " ", "body").validationError, Some("missingSubject"))
    assertEquals(MailDraft("a@b.com", "subject", " ").validationError, Some("missingBody"))
    assertEquals(MailDraft("opa.jürgen@gmail.com; a@b.com", "s", "b").validationError, None)
  }

  test("sending validates, records a local read plain-text message and prevents ID reuse") {
    assertEquals(start.send(MailDraft(), "new", "me@example.com", at), Left("invalidRecipient"))
    val d = MailDraft("a@b.com, c@d.org", " subject ", "<script>plain text</script>")
    assertEquals(start.send(d, "1", "me@example.com", at), Left("duplicateId"))
    assertEquals(start.send(d, " ", "me@example.com", at), Left("duplicateId"))
    val sent = start.send(d, "new", "me@example.com", at).toOption.get
    val m = sent.mailById("new").get
    assertEquals(sent.folderOf("new"), MailFolder.SENT); assertEquals(m.subject, "subject")
    assertEquals(m.recipients, List("a@b.com", "c@d.org")); assert(!m.bodyHtml); assert(sent.isRead(m))
    assertEquals(sent.mails, start.mails, "sent messages live in the event chain")
    assertEquals(sent.mailEvents.map(_.timestamp), Seq(at))
  }

  test("the saved state is the event chain and round-trips through the format codec") {
    val state = replay(OpenMailEvent("2", at), MoveMailEvent("2", MailFolder.ARCHIVE, at),
      HoveredOverLinkInMailEvent("2", "https://bank.example.invalid", at),
      ClickedOnLinkInMailEvent("2", "https://bank.example.invalid", at)).send(MailDraft("a@b.com", "s", "b"), "new", "me@x.org", at).toOption.get
    val json = MailEditorFormat.stateSerializer.serialize(state)
    assertEquals(MailEditorFormat.stateSerializer.deserialize(json), state)
    val events = ujson.read(json)("mailEvents").arr
    assertEquals(events.map(_("$type").str).toSeq, Seq("OpenMailEvent", "MoveMailEvent", "HoveredOverLinkInMailEvent",
      "ClickedOnLinkInMailEvent", "SendMailEvent"))
    assertEquals(events(1)("movedTo").str, "archive")
    assertEquals(events(0)("timestamp").str, "2026-11-28T12:00:00.123456789Z")
    intercept[Exception](upickle.default.read[MailFolder](ujson.Str("Papierkorb")))
  }

  test("reply and forward preserve context without repeating subject prefixes") {
    val attached = mail.copy(subject = "Re: Hello", attachment = Some("invoice.pdf.exe"))
    val reply = MailDraft.reply(attached, "quoted")
    assertEquals(reply.to, attached.sender); assertEquals(reply.subject, "Re: Hello")
    assertEquals(reply.attachment, None); assert(reply.body.contains("quoted"))
    val forward = MailDraft.forward(attached.copy(subject = "Fwd: Hello"), "quoted")
    assertEquals(forward.to, ""); assertEquals(forward.subject, "Fwd: Hello")
    assertEquals(forward.attachment, attached.attachment)
  }

  test("registered workbook JSON serialization retains initial mails and configuration") {
    val mails = Seq(mail, other)
    val elements = List(MailInteraction("interaction", mails, "a@b.com", true), MailEditor("editor", mails, "c@d.com", false))
    for (element <- elements; serializer <- List(WorkbookElementFactory.serializerRefBasedJson))
      assertEquals(serializer.deserialize(serializer.serialize(element)), element)
  }

  test("element definitions without fields default to an empty mailbox and the element's compose setting") {
    assertEquals(WorkbookElementFactory.parse(WorkbookElementSerializable("mail", "MailInteraction", Map.empty)), MailInteraction("mail"))
    assert(WorkbookElementFactory.parse(WorkbookElementSerializable("mail", "MailEditor", Map.empty)) == MailEditor("mail", allowCompose = true))
  }
}
