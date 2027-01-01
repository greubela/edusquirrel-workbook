package it.evadid.workbook.interactions.mailbox

import it.evadid.core.util.time.InfoUtil
import upickle.default.*

import java.time.Instant

case class MailSortingResult(total: Int, sorted: Int, correct: Int) derives ReadWriter {
  def completed: Boolean = total > 0 && sorted == total

  def passed: Boolean = completed && correct == total
}

/** The grading information of [[it.evadid.workbook.abstractions.InteractionFormat.MailboxFormat]], shared by its graders. */
case class MailboxGradingInfo(sorting: MailSortingResult, uncheckedLinkClicks: Int) derives ReadWriter

/** The saved answer of a mailbox: its initial messages and the chain of the learner's actions on them. Folders,
  * read status, sent messages and the sorting result are all derived by replaying `mailEvents`. Only events that
  * apply to the mailbox at their position are recorded, so a replayed state always equals the saved one.
  */
case class MailboxState(mails: Seq[Mail], mailEvents: Seq[MailboxEvent] = Nil) derives ReadWriter {
  /** The initial messages followed by those sent locally, in sending order. */
  lazy val allMails: Seq[Mail] = mails ++ mailEvents.collect { case SendMailEvent(mail, _) => mail }
  private lazy val mailsById: Map[String, Mail] = allMails.map(m => m.id -> m).toMap

  lazy val folderOf: Map[String, MailFolder] = mailEvents.foldLeft(mails.map(m => m.id -> m.initialFolder).toMap) {
    case (folders, MoveMailEvent(id, target, _)) => folders.updated(id, target)
    case (folders, SendMailEvent(mail, _)) => folders.updated(mail.id, MailFolder.SENT)
    case (folders, _) => folders
  }
  lazy val mailsByFolder: Map[MailFolder, Seq[Mail]] =
    MailFolder.values.map(folder => folder -> allMails.filter(m => folderOf(m.id) == folder)).toMap

  private lazy val readIds: Set[String] = mailEvents.foldLeft(mails.filter(_.initialFolder == MailFolder.SENT).map(_.id).toSet) {
    case (read, OpenMailEvent(id, _)) => read + id
    case (read, SendMailEvent(mail, _)) => read + mail.id
    case (read, MarkMailUnreadEvent(id, _)) => read - id
    case (read, _) => read
  }
  lazy val unreadMails: Set[Mail] = allMails.filterNot(m => readIds(m.id)).toSet

  def mailsIn(folder: MailFolder): Seq[Mail] = mailsByFolder(folder)

  /** The folder a mailbox opens in, and its preview shows: the first that holds messages, or the inbox while none does. */
  def openingFolder: MailFolder = MailFolder.values.find(mailsIn(_).nonEmpty).getOrElse(MailFolder.INBOX)

  def mailById(id: String): Option[Mail] = mailsById.get(id)

  def isRead(mail: Mail): Boolean = readIds(mail.id)

  /** Grading evaluates final placements, so repeated actions cannot inflate the result; sent messages have no answer. */
  lazy val sortingResult: MailSortingResult = {
    val exerciseMails = mails.filter(_.expectedFolder.isDefined)
    MailSortingResult(exerciseMails.size, exerciseMails.count(m => folderOf(m.id) != MailFolder.INBOX),
      exerciseMails.count(m => m.expectedFolder.contains(folderOf(m.id))))
  }

  /** Link clicks whose destination the learner had not checked in that mail before; the phishing risk the
    * exercises teach to avoid.
    */
  lazy val uncheckedLinkClicks: Seq[ClickedOnLinkInMailEvent] = mailEvents.foldLeft((Set.empty[(String, String)],
    Seq.empty[ClickedOnLinkInMailEvent])) {
    case ((checked, unchecked), HoveredOverLinkInMailEvent(id, destination, _)) => (checked + (id -> destination), unchecked)
    case ((checked, unchecked), click: ClickedOnLinkInMailEvent) =>
      (checked, if (checked(click.mailId -> click.clickedDestination)) unchecked else unchecked :+ click)
    case (result, _) => result
  }._2

  /** Whether `event` applies to the mailbox as it is now. */
  def accepts(event: MailboxEvent): Boolean = event match {
    case SendMailEvent(mail, _) => mail.id.trim.nonEmpty && !mailsById.contains(mail.id) &&
      mail.initialFolder == MailFolder.SENT && mail.expectedFolder.isEmpty
    case MoveMailEvent(id, target, _) => mailsById.contains(id) && target != MailFolder.SENT && !folderOf.get(id).contains(target)
    case MarkMailUnreadEvent(id, _) => readIds(id)
    case OpenedAttachmentEvent(id, attachment, _) => mailById(id).exists(_.attachment.contains(attachment))
    case other => mailsById.contains(other.mailId)
  }

  /** This state followed by `event`, or unchanged if the event does not apply. */
  def withEvent(event: MailboxEvent): MailboxState =
    if (accepts(event)) copy(mailEvents = mailEvents :+ event) else this

  /** Opening a message records it as opened, unless it is already shown (`shown`) and read. */
  def opened(id: String, shown: Boolean, at: Instant): MailboxState =
    if (shown && mailById(id).exists(isRead)) this else withEvent(OpenMailEvent(id, at))

  /** What the graders report: the sorting result and the link clicks without a prior check. */
  lazy val gradingInfo: MailboxGradingInfo = MailboxGradingInfo(sortingResult, uncheckedLinkClicks.size)

  /** Sending validates the draft and records it as a plain-text message from `account`. */
  def send(draft: MailDraft, id: String, account: String, timestamp: Instant): Either[MailDraftError, MailboxState] =
    draft.validationError.map(Left(_)).getOrElse {
      val event = SendMailEvent(draft.toMail(id, account, InfoUtil.datetimeFormattedInFull(timestamp)), timestamp)
      Either.cond(accepts(event), withEvent(event), MailDraftError.DuplicateId)
    }

  /** Fails unless the initial messages are well-formed and every event applies at its position. */
  def validate(): Unit = {
    require(mails.map(_.id).distinct.size == mails.size, "Mail IDs must be unique")
    require(mails.forall(_.expectedFolder.forall(MailFolder.sortingTargets.contains)), "Expected folder must be a sorting target")
    require(mails.forall(m => m.initialFolder != MailFolder.SENT || m.expectedFolder.isEmpty), "Sent mails have no expected folder")
    require(MailboxState.replay(mails, mailEvents) == this, "Mail events do not apply to this mailbox")
  }
}

object MailboxState {
  def initial(mails: Seq[Mail]): MailboxState = {
    val state = MailboxState(mails)
    state.validate()
    state
  }

  /** Records the applicable `events` in order. */
  def replay(mails: Seq[Mail], events: Seq[MailboxEvent]): MailboxState =
    events.foldLeft(MailboxState(mails))(_.withEvent(_))
}
