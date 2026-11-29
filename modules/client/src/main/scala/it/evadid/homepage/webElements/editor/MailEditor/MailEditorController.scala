package it.evadid.homepage.webElements.editor.MailEditor

import com.raquo.laminar.api.L.*
import it.evadid.workbook.interactions.emailSimulator.*

import java.time.Instant

/** UI decisions are independent of DOM, fullscreen and synchronization services. Every learner action on a message
  * becomes a [[MailboxEvent]] of the bound state; folder, selection, draft and notices are transient view state.
  */
class MailEditorController(val state: Var[MailEditorState], val allowCompose: Boolean, now: () => Instant = () => Instant.now(),
                           hoverDwellMillis: Int = MailEditorController.hoverDwellMillis) {
  val folder = Var(MailFolder.INBOX)
  val selection = Var(Option.empty[String])
  val draft = Var(Option.empty[MailDraft])
  val notice = Var("")
  val hoverUrl = Var("")
  val showFeedback = Var(false)
  /** The link the pointer or focus rests on, as the event it becomes once it has rested there long enough. */
  private val pendingHover = Var(Option.empty[HoveredOverLinkInMailEvent])
  /** Hovers that lasted `hoverDwellMillis` without a click; the editor records them while it is mounted. */
  val completedHovers: EventStream[HoveredOverLinkInMailEvent] =
    pendingHover.signal.changes.debounce(hoverDwellMillis).collect { case Some(hover) => hover }
  val mails: Signal[Seq[Mail]] = state.signal.combineWith(folder.signal).map((s, f) => s.mailsIn(f))
  val selected: Signal[Option[Mail]] = mails.combineWith(selection.signal).map((ms, id) => ms.find(m => id.contains(m.id)))
  def selectedNow: Option[Mail] = state.now().mailsIn(folder.now()).find(m => selection.now().contains(m.id))
  private def record(event: Instant => MailboxEvent): Unit = state.update(_.withEvent(event(now())))
  private def clearHover(): Unit = { hoverUrl.set(""); pendingHover.set(None) }

  def selectFolder(value: MailFolder): Unit = { folder.set(value); selection.set(None); clearHover() }
  /** Opening a message of the current folder records it as opened, unless it is already open and read. */
  def selectMail(id: String): Unit = state.now().mailsIn(folder.now()).find(_.id == id).foreach { mail =>
    if (!selection.now().contains(id) || !state.now().isRead(mail)) record(OpenMailEvent(id, _))
    selection.set(Some(id)); clearHover()
  }
  def moveSelected(target: MailFolder): Unit = selectedNow.foreach { m =>
    record(MoveMailEvent(m.id, target, _)); selection.set(None); clearHover()
  }
  def unread(): Unit = selectedNow.foreach(m => record(MarkMailUnreadEvent(m.id, _)))
  /** Shows the link's destination; resting on the same link keeps the time the check started. */
  def pointAtLink(mail: Mail, destination: String): Unit = {
    hoverUrl.set(destination)
    if (!pendingHover.now().exists(h => h.mailId == mail.id && h.hoveredDestination == destination))
      pendingHover.set(Some(HoveredOverLinkInMailEvent(mail.id, destination, now())))
  }
  def leaveLink(): Unit = clearHover()
  def recordHover(hover: HoveredOverLinkInMailEvent): Unit = state.update(_.withEvent(hover))
  /** A click ends a pending hover unrecorded: pointing at a link on the way to clicking it is no check. */
  def followLink(mail: Mail, destination: String): Unit = {
    pendingHover.set(None); hoverUrl.set(destination); notice.set("linkSimulated")
    record(ClickedOnLinkInMailEvent(mail.id, destination, _))
  }
  def openAttachment(mail: Mail, attachment: String): Unit = {
    notice.set("attachmentSimulated"); record(OpenedAttachmentEvent(mail.id, attachment, _))
  }
  def beginDraft(value: MailDraft): Unit = if (allowCompose) { draft.set(Some(value)); notice.set("") }
  def cancelDraft(): Unit = { draft.set(None); notice.set("") }
  def send(id: String, account: String): Boolean =
    if (!allowCompose) false
    else draft.now().exists(d => state.now().send(d, id, account, now()) match {
      case Left(error) => notice.set(error); false
      case Right(updated) =>
        state.set(updated); draft.set(None); folder.set(MailFolder.SENT)
        selection.set(Some(id)); notice.set("sentLocally"); true
    })
}

object MailEditorController {
  /** How long a link must be pointed at or focused before its destination counts as checked. */
  val hoverDwellMillis = 1000
  /** The label keys `notice` takes besides the empty default; draft validation adds its errors. */
  val notices: Seq[String] = Seq("attachmentSimulated", "linkSimulated", "sentLocally", "duplicateId",
    "invalidRecipient", "missingSubject", "missingBody")
}
