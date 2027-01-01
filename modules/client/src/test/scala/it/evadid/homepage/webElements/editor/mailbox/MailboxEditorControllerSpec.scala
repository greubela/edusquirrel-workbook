package it.evadid.homepage.webElements.editor.mailbox

import com.raquo.laminar.api.L.*
import com.raquo.airstream.ownership.ManualOwner
import it.evadid.workbook.interactions.mailbox.*
import it.evadid.workbook.abstractions.InteractionFormat.MailboxFormat
import it.evadid.workbook.content.wip.PhishingMailboxData
import munit.FunSuite

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js.timers.setTimeout

class MailboxEditorControllerSpec extends FunSuite {
  private val at = Instant.parse("2026-11-28T12:00:00.123456789Z")

  private def controller(compose: Boolean = true): MailboxEditorController = new MailboxEditorController(
    Var(MailboxState.initial(PhishingMailboxData.mails)), PhishingMailboxData.mails, compose, () => at)

  private def ids(c: MailboxEditorController) = c.mailboxNow.allMails.map(_.id)

  test("selection opens a message once; navigation clears selection without changing mail order") {
    val c = controller();
    val start = ids(c)
    c.selectMail(start.head);
    c.selectMail(start.head)
    assert(c.mailboxNow.isRead(c.selectedNow.get))
    assertEquals(c.state.now().read, Set(start.head))
    assertEquals(ids(c), start)
    c.selectFolder(MailFolder.TRASH);
    assertEquals(c.selectedNow, None)
    c.selectMail(start.head);
    assertEquals(c.selection.now(), None)
  }

  test("moves and unread marks change the answer, which restores as it was") {
    val c = controller();
    val id = ids(c).head
    val targets = List(MailFolder.ARCHIVE, MailFolder.MARKED, MailFolder.TRASH, MailFolder.INBOX)
    for (target <- targets) {
      c.selectMail(id); c.unread(); c.moveSelected(target)
      assertEquals(c.selection.now(), None)
      c.selectFolder(target); c.selectMail(id)
      assertEquals(c.mailboxNow.folderOf(id), target)
    }
    val restored = MailboxFormat.stateSerializer.deserialize(MailboxFormat.stateSerializer.serialize(c.state.now()))
    assertEquals(restored, c.state.now())
    assertEquals(restored, MailboxState.initial(PhishingMailboxData.mails).copy(read = Set(id)), "back in the inbox, only read")
  }

  test("links and attachments are only simulated but recorded with their destination") {
    val c = controller()
    val attached = c.mailboxNow.allMails.find(_.attachment.isDefined).get
    c.followLink(attached, "https://bank.example.invalid")
    assertEquals(c.notice.now(), MailNotice.LinkSimulated);
    assertEquals(c.hoverUrl.now(), "https://bank.example.invalid")
    c.openAttachment(attached)
    assertEquals(c.notice.now(), MailNotice.AttachmentSimulated)
    assertEquals(c.state.now().linkClicks, Set(LinkClick(MailLink(attached.id, "https://bank.example.invalid"), checked = false)))
    assertEquals(c.state.now().openedAttachments, Set(attached.id))
  }

  private given ExecutionContext = ExecutionContext.global

  private def after(millis: Int): Future[Unit] = {
    val done = Promise[Unit]();
    setTimeout(millis)(done.success(()));
    done.future
  }

  test("a link counts as checked only when pointed at for the dwell time without clicking") {
    val c = new MailboxEditorController(Var(MailboxState.initial(PhishingMailboxData.mails)), PhishingMailboxData.mails, true, hoverDwellMillis = 30)
    val owner = ManualOwner()
    c.completedHovers.foreach(c.recordHover)(using owner)
    val mail = c.mailboxNow.allMails.head
    val (bank, other) = ("https://bank.example.invalid", "https://other.invalid")
    c.pointAtLink(mail, bank);
    c.leaveLink()
    c.pointAtLink(mail, bank);
    c.followLink(mail, bank)
    (for {
      _ <- after(80)
      _ = assertEquals(c.state.now().checkedLinks, Set.empty[MailLink], "a short hover and pointing on the way to a click are no check")
      _ = {
        c.pointAtLink(mail, other);
        c.pointAtLink(mail, other)
      }
      _ <- after(80)
    } yield {
      assertEquals(c.state.now().checkedLinks, Set(MailLink(mail.id, other)))
      assertEquals(c.hoverUrl.now(), other)
      assertEquals(c.state.now().uncheckedLinks, Set(MailLink(mail.id, bank)))
    }).andThen(_ => owner.killSubscriptions())
  }

  test("stale selection cannot act on messages moved by synchronization") {
    val c = controller();
    val id = ids(c).head
    c.selectMail(id)
    c.state.set(c.mailboxNow.moved(id, MailFolder.TRASH).state)
    c.moveSelected(MailFolder.ARCHIVE);
    c.unread()
    assertEquals(c.mailboxNow.folderOf(id), MailFolder.TRASH)
    assert(c.state.now().read(id))
  }

  test("composing is enforced by the controller as well as the toolbar") {
    val c = controller(false);
    val start = c.state.now()
    c.beginDraft(MailDraft("a@b.com", "s", "b"));
    assertEquals(c.draft.now(), None)
    c.draft.set(Some(MailDraft("a@b.com", "s", "b")))
    assert(!c.send("id", "a@b.com"));
    assertEquals(c.state.now(), start)
  }

  test("invalid drafts stay visible; sending and cancellation only affect local state") {
    val c = controller();
    val start = c.state.now()
    c.beginDraft(MailDraft());
    assert(!c.send("new", "me@example.com"))
    assertEquals(c.notice.now(), MailNotice.DraftRejected(MailDraftError.InvalidRecipient));
    assert(c.draft.now().isDefined)
    assertEquals(c.state.now(), start)
    c.cancelDraft();
    assertEquals(c.state.now(), start)
    c.beginDraft(MailDraft("a@b.com", "s", "b"));
    assert(c.send("new", "me@example.com"))
    assertEquals(c.folder.now(), MailFolder.SENT);
    assertEquals(c.selectedNow.get.id, "new")
    assertEquals(c.draft.now(), None);
    assertEquals(c.mailboxNow.sortingResult.total, 15)
    assertEquals(c.state.now().sent.map(_.id), Seq("new"))
  }

  test("all 15 original examples retain independent expected placement and simulated attachments") {
    val inbox = Mailbox(PhishingMailboxData.mails, MailboxState.initial(PhishingMailboxData.mails))
    assertEquals(inbox.mails.size, 15)
    assertEquals(inbox.mailsIn(MailFolder.INBOX).size, 15)
    assert(inbox.mails.forall(m => m.bodyHtml && m.expectedFolder.isDefined))
    assert(inbox.mails.exists(_.attachment.exists(_.endsWith(".exe"))))
    val sorted = inbox.mails.foldLeft(inbox)((s, m) => s.moved(m.id, m.expectedFolder.get))
    assert(sorted.sortingResult.passed)
  }

  test("local image paths exclude remote URLs, traversal and active formats") {
    assert(MailBody.allowedImage("pics/telekom.png"))
    for (src <- List("https://attacker/pics/x.png", "//attacker/x.png", "pics/../x.png", "pics/x.svg", "pics/x.png?secret", "data:image/png;base64,abc"))
      assert(!MailBody.allowedImage(src))
  }
}
