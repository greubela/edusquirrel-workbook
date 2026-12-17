package it.evadid.homepage.webElements.editor.mailbox

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.emailSimulator.*

import java.time.Instant

/** The status line's message: the simulation notice, the outcome of a simulated action or why a draft was rejected. */
enum MailNotice(val label: LanguageMapContentId) {
  case Simulation extends MailNotice(InteractionEditorLabel.MailEditor("Simulation"))
  case LinkSimulated extends MailNotice(InteractionEditorLabel.MailEditor("LinkSimulated"))
  case AttachmentSimulated extends MailNotice(InteractionEditorLabel.MailEditor("AttachmentSimulated"))
  case SentLocally extends MailNotice(InteractionEditorLabel.MailEditor("SentLocally"))
  case DraftRejected(error: MailDraftError) extends MailNotice(error.label)
}

object MailNotice {
  val all: Seq[MailNotice] = Seq(Simulation, LinkSimulated, AttachmentSimulated, SentLocally) ++ MailDraftError.values.map(DraftRejected(_))
}

/** UI decisions are independent of DOM, fullscreen and synchronization services. Every learner action on a message
  * becomes a [[MailboxEvent]] of the bound state; folder, selection, draft and notices are transient view state.
  */
class MailboxEditorController(val state: Var[MailboxState], val allowCompose: Boolean, now: () => Instant = () => Instant.now(),
    hoverDwellMillis: Int = MailboxEditorController.hoverDwellMillis) {
  val folder = Var(MailFolder.INBOX)
  val selection = Var(Option.empty[String])
  val draft = Var(Option.empty[MailDraft])
  val notice = Var(MailNotice.Simulation)
  val hoverUrl = Var("")
  /** The link the pointer or focus rests on, as the event it becomes once it has rested there long enough. */
  private val pendingHover = Var(Option.empty[HoveredOverLinkInMailEvent])
  /** Hovers that lasted `hoverDwellMillis` without a click; the editor records them while it is mounted. */
  val completedHovers: EventStream[HoveredOverLinkInMailEvent] =
    pendingHover.signal.changes.debounce(hoverDwellMillis).collect { case Some(hover) => hover }

  private def selectedIn(state: MailboxState, folder: MailFolder, id: Option[String]): Option[Mail] =
    state.mailsIn(folder).find(m => id.contains(m.id))

  val mails: Signal[Seq[Mail]] = state.signal.combineWith(folder.signal).map((s, f) => s.mailsIn(f))
  val selected: Signal[Option[Mail]] = state.signal.combineWith(folder.signal, selection.signal).map(selectedIn)

  def selectedNow: Option[Mail] = selectedIn(state.now(), folder.now(), selection.now())

  private def record(event: Instant => MailboxEvent): Unit = state.update(_.withEvent(event(now())))

  private def clearHover(): Unit = {
    hoverUrl.set("");
    pendingHover.set(None)
  }

  def selectFolder(value: MailFolder): Unit = {
    folder.set(value);
    selection.set(None);
    clearHover()
  }

  /** Opening a message of the current folder records it as opened, unless it is already open and read. */
  def selectMail(id: String): Unit = state.now().mailsIn(folder.now()).find(_.id == id).foreach { mail =>
    if (!selection.now().contains(id) || !state.now().isRead(mail)) record(OpenMailEvent(id, _))
    selection.set(Some(id));
    clearHover()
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
    pendingHover.set(None);
    hoverUrl.set(destination);
    notice.set(MailNotice.LinkSimulated)
    record(ClickedOnLinkInMailEvent(mail.id, destination, _))
  }

  def openAttachment(mail: Mail, attachment: String): Unit = {
    notice.set(MailNotice.AttachmentSimulated);
    record(OpenedAttachmentEvent(mail.id, attachment, _))
  }

  def beginDraft(value: MailDraft): Unit = if (allowCompose) {
    draft.set(Some(value));
    notice.set(MailNotice.Simulation)
  }

  def cancelDraft(): Unit = {
    draft.set(None);
    notice.set(MailNotice.Simulation)
  }

  def send(id: String, account: String): Boolean =
    if (!allowCompose) false
    else draft.now().exists(d => state.now().send(d, id, account, now()) match {
      case Left(error) => notice.set(MailNotice.DraftRejected(error)); false
      case Right(updated) =>
        state.set(updated);
        draft.set(None);
        folder.set(MailFolder.SENT)
        selection.set(Some(id));
        notice.set(MailNotice.SentLocally);
        true
    })
}

object MailboxEditorController {
  /** How long a link must be pointed at or focused before its destination counts as checked. */
  val hoverDwellMillis = 1000
}
