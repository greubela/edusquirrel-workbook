package it.evadid.workbook.interactions.mailbox

import it.evadid.core.util.time.InfoUtil

import java.time.Instant

/** A mailbox as the learner left it: the task's `mails` with the answer `state`. Folders, read status and the sorting
  * result are derived here, and every change of the answer is made here; one that does not apply changes nothing.
  */
final case class Mailbox(mails: Seq[Mail], state: MailboxState) {
  /** The task's mails followed by those sent locally, in sending order. */
  lazy val allMails: Seq[Mail] = mails ++ state.sent
  private lazy val mailsById: Map[String, Mail] = allMails.map(mail => mail.id -> mail).toMap
  lazy val folderOf: Map[String, MailFolder] = allMails.map(mail => mail.id -> state.movedTo.getOrElse(mail.id, mail.initialFolder)).toMap
  lazy val mailsByFolder: Map[MailFolder, Seq[Mail]] =
    MailFolder.values.map(folder => folder -> allMails.filter(mail => folderOf(mail.id) == folder)).toMap

  def mailsIn(folder: MailFolder): Seq[Mail] = mailsByFolder(folder)

  /** The folder a mailbox opens in, and its preview shows: the first that holds messages, or the inbox while none does. */
  def openingFolder: MailFolder = MailFolder.values.find(mailsIn(_).nonEmpty).getOrElse(MailFolder.INBOX)

  def mailById(id: String): Option[Mail] = mailsById.get(id)

  def isRead(mail: Mail): Boolean = state.read(mail.id)

  /** Grading evaluates final placements, so repeated actions cannot inflate the result; sent mails have no answer. */
  lazy val sortingResult: MailSortingResult = {
    val exerciseMails = mails.filter(_.expectedFolder.isDefined)
    MailSortingResult(exerciseMails.size, exerciseMails.count(mail => folderOf(mail.id) != MailFolder.INBOX),
      exerciseMails.count(mail => mail.expectedFolder.contains(folderOf(mail.id))))
  }

  /** Opening a mail marks it read. */
  def opened(id: String): Mailbox = changedIf(mailsById.contains(id))(state.copy(read = state.read + id))

  def markedUnread(id: String): Mailbox = changedIf(mailsById.contains(id))(state.copy(read = state.read - id))

  /** Deleting is moving to [[MailFolder.TRASH]]; restoring is moving to [[MailFolder.INBOX]]. Only sending fills
    * [[MailFolder.SENT]].
    */
  def moved(id: String, target: MailFolder): Mailbox = changedIf(target != MailFolder.SENT && mailsById.contains(id))(
    state.copy(movedTo = if mailsById(id).initialFolder == target then state.movedTo - id else state.movedTo.updated(id, target)))

  /** The learner checked `link`'s real destination without clicking ([[MailLink.checkMillis]]). */
  def linkChecked(link: MailLink): Mailbox = changedIf(mailsById.contains(link.mailId))(state.copy(checkedLinks = state.checkedLinks + link))

  def linkFollowed(link: MailLink): Mailbox =
    changedIf(mailsById.contains(link.mailId))(state.copy(linkClicks = state.linkClicks + LinkClick(link, state.checkedLinks(link))))

  def attachmentOpened(id: String): Mailbox =
    changedIf(mailById(id).exists(_.attachment.isDefined))(state.copy(openedAttachments = state.openedAttachments + id))

  /** Sending validates the draft and adds it to [[MailFolder.SENT]], read, as a plain-text mail from `account`. There is
    * no mail transport.
    */
  def send(draft: MailDraft, id: String, account: String, timestamp: Instant): Either[MailDraftError, Mailbox] =
    draft.validationError.toLeft(()).flatMap(_ => Either.cond(id.trim.nonEmpty && !mailsById.contains(id),
      copy(state = state.copy(sent = state.sent :+ draft.toMail(id, account, InfoUtil.datetimeFormattedInFull(timestamp)), read = state.read + id)),
      MailDraftError.DuplicateId))

  private def changedIf(applies: Boolean)(changed: => MailboxState): Mailbox = if applies then copy(state = changed) else this

  /** Fails unless the answer fits the task's mails. */
  def validate(): Unit = {
    val ids = allMails.map(_.id)
    require(ids.distinct.size == ids.size && state.sent.forall(_.id.trim.nonEmpty), "Mail IDs must be unique")
    require(state.sent.forall(mail => mail.initialFolder == MailFolder.SENT && mail.expectedFolder.isEmpty), "Sent mails lie in Sent and have no expected folder")
    require(state.movedTo.forall((id, folder) => folder != MailFolder.SENT && mailById(id).exists(_.initialFolder != folder)), "Mails are moved to another folder, but not to Sent")
    require((state.read ++ (state.checkedLinks ++ state.linkClicks.map(_.link)).map(_.mailId)).forall(mailsById.contains), "The answer names unknown mails")
    require(state.openedAttachments.forall(mailById(_).exists(_.attachment.isDefined)), "An opened attachment belongs to no mail")
  }
}

object Mailbox {
  /** Fails unless `mails` are well-formed as a task's. */
  def validateMails(mails: Seq[Mail]): Unit = {
    require(mails.map(_.id).distinct.size == mails.size, "Mail IDs must be unique")
    require(mails.forall(_.expectedFolder.forall(MailFolder.sortingTargets.contains)), "Expected folder must be a sorting target")
    require(mails.forall(mail => mail.initialFolder != MailFolder.SENT || mail.expectedFolder.isEmpty), "Sent mails have no expected folder")
  }
}
