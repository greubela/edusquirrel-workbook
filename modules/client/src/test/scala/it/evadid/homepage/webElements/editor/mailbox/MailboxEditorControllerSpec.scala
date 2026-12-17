package it.evadid.homepage.webElements.editor.mailbox

import com.raquo.laminar.api.L.*
import com.raquo.airstream.ownership.ManualOwner
import it.evadid.workbook.interactions.emailSimulator.*
import it.evadid.workbook.abstractions.InteractionFormat.MailboxFormat
import it.evadid.workbook.content.wip.PhishingMailboxData
import munit.FunSuite

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js.timers.setTimeout

class MailboxEditorControllerSpec extends FunSuite {
  private val at = Instant.parse("2026-11-28T12:00:00.123456789Z")

  private def controller(compose: Boolean = true): MailboxEditorController = new MailboxEditorController(
    Var(MailboxState.initial(PhishingMailboxData.mails)), compose, () => at)

  private def ids(c: MailboxEditorController) = c.state.now().allMails.map(_.id)

  test("selection opens a message once; navigation clears selection without changing mail order") {
    val c = controller();
    val start = ids(c)
    c.selectMail(start.head);
    c.selectMail(start.head)
    assert(c.state.now().isRead(c.selectedNow.get))
    assertEquals(c.state.now().mailEvents, Seq(OpenMailEvent(start.head, at)))
    assertEquals(ids(c), start)
    c.selectFolder(MailFolder.TRASH);
    assertEquals(c.selectedNow, None)
    c.selectMail(start.head);
    assertEquals(c.selection.now(), None)
  }

  test("moves and unread marks are recorded as events and replay after a restore") {
    val c = controller();
    val id = ids(c).head
    val targets = List(MailFolder.ARCHIVE, MailFolder.MARKED, MailFolder.TRASH, MailFolder.INBOX)
    for (target <- targets) {
      c.selectMail(id); c.unread(); c.moveSelected(target)
      assertEquals(c.selection.now(), None)
      c.selectFolder(target); c.selectMail(id)
      assertEquals(c.state.now().folderOf(id), target)
    }
    assertEquals(c.state.now().mailEvents.collect { case MoveMailEvent(_, to, _) => to }, targets)
    val restored = MailboxFormat.stateSerializer.deserialize(MailboxFormat.stateSerializer.serialize(c.state.now()))
    assertEquals(restored, c.state.now())
    restored.validate()
    assert(restored.isRead(restored.mailById(id).get))
  }

  test("links and attachments are only simulated but recorded with their destination") {
    val c = controller()
    val attached = c.state.now().allMails.find(_.attachment.isDefined).get
    c.followLink(attached, "https://bank.example.invalid")
    assertEquals(c.notice.now(), MailNotice.LinkSimulated);
    assertEquals(c.hoverUrl.now(), "https://bank.example.invalid")
    c.openAttachment(attached, attached.attachment.get)
    assertEquals(c.notice.now(), MailNotice.AttachmentSimulated)
    assertEquals(c.state.now().mailEvents, Seq(ClickedOnLinkInMailEvent(attached.id, "https://bank.example.invalid", at),
      OpenedAttachmentEvent(attached.id, attached.attachment.get, at)))
  }

  private given ExecutionContext = ExecutionContext.global

  private def after(millis: Int): Future[Unit] = {
    val done = Promise[Unit]();
    setTimeout(millis)(done.success(()));
    done.future
  }

  private def hovers(c: MailboxEditorController) = c.state.now().mailEvents.collect { case h: HoveredOverLinkInMailEvent => h }

  test("a link counts as checked only when pointed at for the dwell time without clicking") {
    val clock = Var(at)
    val c = new MailboxEditorController(Var(MailboxState.initial(PhishingMailboxData.mails)), true, () => clock.now(), hoverDwellMillis = 30)
    val owner = ManualOwner()
    c.completedHovers.foreach(c.recordHover)(using owner)
    val mail = c.state.now().allMails.head
    val (bank, other) = ("https://bank.example.invalid", "https://other.invalid")
    c.pointAtLink(mail, bank);
    c.leaveLink()
    c.pointAtLink(mail, bank);
    c.followLink(mail, bank)
    (for {
      _ <- after(80)
      _ = assertEquals(hovers(c), Nil, "a short hover and pointing on the way to a click are no check")
      _ = {
        c.pointAtLink(mail, other);
        clock.set(at.plusSeconds(1));
        c.pointAtLink(mail, other)
      }
      _ <- after(80)
    } yield {
      assertEquals(hovers(c), Seq(HoveredOverLinkInMailEvent(mail.id, other, at)), "focus after pointing keeps the start")
      assertEquals(c.hoverUrl.now(), other)
      assertEquals(c.state.now().uncheckedLinkClicks.map(_.clickedDestination), Seq(bank))
    }).andThen(_ => owner.killSubscriptions())
  }

  test("stale selection cannot act on messages moved by synchronization") {
    val c = controller();
    val id = ids(c).head
    c.selectMail(id)
    c.state.update(_.withEvent(MoveMailEvent(id, MailFolder.TRASH, at)))
    c.moveSelected(MailFolder.ARCHIVE);
    c.unread()
    assertEquals(c.state.now().folderOf(id), MailFolder.TRASH)
    assert(c.state.now().isRead(c.state.now().mailById(id).get))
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
    assertEquals(c.state.now().sortingResult.total, 15)
    assertEquals(c.state.now().mailEvents.map(_.timestamp), Seq(at))
  }

  test("all 15 original examples retain independent expected placement and simulated attachments") {
    val inbox = MailboxState.initial(PhishingMailboxData.mails)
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
