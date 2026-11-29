package it.evadid.homepage.webElements.editor.code.MailEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.MailEditor.{MailBody, MailEditorController}
import it.evadid.workbook.interactions.emailSimulator.*
import it.evadid.workbook.abstractions.InteractionFormat.MailInteractionFormat
import it.evadid.homepage.workbook.content.wip.PhishingMailboxData
import munit.FunSuite

import java.time.Instant

class MailEditorControllerSpec extends FunSuite {
  private val at = Instant.parse("2026-11-28T12:00:00.123456789Z")
  private def controller(compose: Boolean = true): MailEditorController = new MailEditorController(
    Var(MailEditorState.initial(PhishingMailboxData.mails)), compose, () => at)
  private def ids(c: MailEditorController) = c.state.now().allMails.map(_.id)

  test("selection opens a message once; navigation clears selection without changing mail order") {
    val c = controller(); val start = ids(c)
    c.selectMail(start.head); c.selectMail(start.head)
    assert(c.state.now().isRead(c.selectedNow.get))
    assertEquals(c.state.now().mailEvents, Seq(OpenMailEvent(start.head, at)))
    assertEquals(ids(c), start)
    c.selectFolder(MailFolder.TRASH); assertEquals(c.selectedNow, None)
    c.selectMail(start.head); assertEquals(c.selection.now(), None)
  }

  test("moves and unread marks are recorded as events and replay after a restore") {
    val c = controller(); val id = ids(c).head
    val targets = List(MailFolder.ARCHIVE, MailFolder.MARKED, MailFolder.IN_PROGRESS, MailFolder.FINISHED, MailFolder.TRASH, MailFolder.INBOX)
    for (target <- targets) {
      c.selectMail(id); c.unread(); c.moveSelected(target)
      assertEquals(c.selection.now(), None)
      c.selectFolder(target); c.selectMail(id)
      assertEquals(c.state.now().folderOf(id), target)
    }
    assertEquals(c.state.now().mailEvents.collect { case MoveMailEvent(_, to, _) => to }, targets)
    val restored = MailInteractionFormat.stateSerializer.deserialize(MailInteractionFormat.stateSerializer.serialize(c.state.now()))
    assertEquals(restored, c.state.now())
    restored.validate()
    assert(restored.isRead(restored.mailById(id).get))
  }

  test("links and attachments are only simulated but recorded with their destination") {
    val c = controller()
    val attached = c.state.now().allMails.find(_.attachment.isDefined).get
    c.followLink(attached, "https://bank.example.invalid")
    assertEquals(c.notice.now(), "linkSimulated"); assertEquals(c.hoverUrl.now(), "https://bank.example.invalid")
    c.openAttachment(attached, attached.attachment.get)
    assertEquals(c.notice.now(), "attachmentSimulated")
    assertEquals(c.state.now().mailEvents, Seq(ClickedOnLinkInMailEvent(attached.id, "https://bank.example.invalid", at),
      OpenedAttachmentEvent(attached.id, attached.attachment.get, at)))
  }

  test("stale selection cannot act on messages moved by synchronization") {
    val c = controller(); val id = ids(c).head
    c.selectMail(id)
    c.state.update(_.withEvent(MoveMailEvent(id, MailFolder.TRASH, at)))
    c.moveSelected(MailFolder.ARCHIVE); c.unread()
    assertEquals(c.state.now().folderOf(id), MailFolder.TRASH)
    assert(c.state.now().isRead(c.state.now().mailById(id).get))
  }

  test("composing is enforced by the controller as well as the toolbar") {
    val c = controller(false); val start = c.state.now()
    c.beginDraft(MailDraft("a@b.com", "s", "b")); assertEquals(c.draft.now(), None)
    c.draft.set(Some(MailDraft("a@b.com", "s", "b")))
    assert(!c.send("id", "a@b.com")); assertEquals(c.state.now(), start)
  }

  test("invalid drafts stay visible; sending and cancellation only affect local state") {
    val c = controller(); val start = c.state.now()
    c.beginDraft(MailDraft()); assert(!c.send("new", "me@example.com"))
    assertEquals(c.notice.now(), "invalidRecipient"); assert(c.draft.now().isDefined)
    assertEquals(c.state.now(), start)
    c.cancelDraft(); assertEquals(c.state.now(), start)
    c.beginDraft(MailDraft("a@b.com", "s", "b")); assert(c.send("new", "me@example.com"))
    assertEquals(c.folder.now(), MailFolder.SENT); assertEquals(c.selectedNow.get.id, "new")
    assertEquals(c.draft.now(), None); assertEquals(c.state.now().sortingResult.total, 15)
    assertEquals(c.state.now().mailEvents.map(_.timestamp), Seq(at))
  }

  test("all 15 original examples retain independent expected placement and simulated attachments") {
    val inbox = MailEditorState.initial(PhishingMailboxData.mails)
    assertEquals(inbox.mails.size, 15)
    assertEquals(inbox.mailsIn(MailFolder.INBOX).size, 15)
    assert(inbox.mails.forall(m => m.bodyHtml && m.expectedFolder.isDefined))
    assert(inbox.mails.exists(_.attachment.exists(_.endsWith(".exe"))))
    val sorted = inbox.mails.foldLeft(inbox)((s, m) => s.withEvent(MoveMailEvent(m.id, m.expectedFolder.get, at)))
    assert(sorted.sortingResult.passed)
  }

  test("local image paths exclude remote URLs, traversal and active formats") {
    assert(MailBody.allowedImage("pics/telekom.png"))
    for (src <- List("https://attacker/pics/x.png", "//attacker/x.png", "pics/../x.png", "pics/x.svg", "pics/x.png?secret", "data:image/png;base64,abc"))
      assert(!MailBody.allowedImage(src))
  }
}
