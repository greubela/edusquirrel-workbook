package it.evadid.homepage.webElements.editor.mailbox

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.mailbox.*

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

/** UI decisions are independent of DOM, fullscreen and synchronization services. Every learner action on a mail
  * changes the bound answer as the [[Mailbox]] of `taskMails` does; folder, selection, draft and notices are transient view state.
  * The folder chosen last is the caller's (`chosenFolder`), who may show it outside the editor too.
  */
class MailboxEditorController(val state: Var[MailboxState], taskMails: Seq[Mail], val allowCompose: Boolean, now: () => Instant = () => Instant.now(),
    hoverDwellMillis: Int = MailLink.checkMillis, chosenFolder: Var[Option[MailFolder]] = Var(None)) {
  /** The mailbox as the answer leaves it. */
  val mailbox: Signal[Mailbox] = state.signal.map(Mailbox(taskMails, _))

  def mailboxNow: Mailbox = Mailbox(taskMails, state.now())

  /** The folder shown: the chosen one; until one is chosen, the one the mailbox opens in, also once that is empty. */
  val folder: Var[MailFolder] = {
    val opening = mailboxNow.openingFolder
    chosenFolder.bimap(_.getOrElse(opening))(Some(_))
  }
  val selection = Var(Option.empty[String])
  val draft = Var(Option.empty[MailDraft])
  val notice = Var(MailNotice.Simulation)
  val hoverUrl = Var("")
  /** The link the pointer or focus rests on, checked once it has rested there long enough. */
  private val pendingHover = Var(Option.empty[MailLink])
  /** Hovers that lasted `hoverDwellMillis` without a click ([[MailLink.checkMillis]]); the editor
    * records them while it is mounted.
    */
  val completedHovers: EventStream[MailLink] =
    pendingHover.signal.changes.debounce(hoverDwellMillis).collect { case Some(hover) => hover }

  private def selectedIn(mailbox: Mailbox, folder: MailFolder, id: Option[String]): Option[Mail] =
    mailbox.mailsIn(folder).find(m => id.contains(m.id))

  val mails: Signal[Seq[Mail]] = mailbox.combineWith(folder.signal).map((m, f) => m.mailsIn(f))
  val selected: Signal[Option[Mail]] = mailbox.combineWith(folder.signal, selection.signal).map(selectedIn)

  def selectedNow: Option[Mail] = selectedIn(mailboxNow, folder.now(), selection.now())

  private def change(by: Mailbox => Mailbox): Unit = state.update(answer => by(Mailbox(taskMails, answer)).state)

  private def clearHover(): Unit = {
    hoverUrl.set("");
    pendingHover.set(None)
  }

  def selectFolder(value: MailFolder): Unit = {
    folder.set(value);
    selection.set(None);
    clearHover()
  }

  /** Opens a mail of the current folder ([[Mailbox.opened]]). */
  def selectMail(id: String): Unit = mailboxNow.mailsIn(folder.now()).find(_.id == id).foreach { mail =>
    change(_.opened(mail.id))
    selection.set(Some(id));
    clearHover()
  }

  def moveSelected(target: MailFolder): Unit = selectedNow.foreach { m =>
    change(_.moved(m.id, target)); selection.set(None); clearHover()
  }

  def unread(): Unit = selectedNow.foreach(m => change(_.markedUnread(m.id)))

  /** Shows the link's destination and starts its check, or continues it while the same link stays pointed at or
    * focused. */
  def pointAtLink(mail: Mail, destination: String): Unit = {
    hoverUrl.set(destination)
    val link = MailLink(mail.id, destination)
    if (!pendingHover.now().contains(link)) pendingHover.set(Some(link))
  }

  def leaveLink(): Unit = clearHover()

  def recordHover(link: MailLink): Unit = change(_.linkChecked(link))

  /** A click ends a pending hover unrecorded: pointing at a link on the way to clicking it is no check. */
  def followLink(mail: Mail, destination: String): Unit = {
    pendingHover.set(None);
    hoverUrl.set(destination);
    notice.set(MailNotice.LinkSimulated)
    change(_.linkFollowed(MailLink(mail.id, destination)))
  }

  def openAttachment(mail: Mail): Unit = {
    notice.set(MailNotice.AttachmentSimulated);
    change(_.attachmentOpened(mail.id))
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
    else draft.now().exists(d => mailboxNow.send(d, id, account, now()) match {
      case Left(error) => notice.set(MailNotice.DraftRejected(error)); false
      case Right(updated) =>
        state.set(updated.state);
        draft.set(None);
        folder.set(MailFolder.SENT)
        selection.set(Some(id));
        notice.set(MailNotice.SentLocally);
        true
    })
}

