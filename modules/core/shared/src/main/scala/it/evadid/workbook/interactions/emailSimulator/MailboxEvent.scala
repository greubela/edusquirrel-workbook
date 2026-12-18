package it.evadid.workbook.interactions.emailSimulator

import it.evadid.core.util.io.serializer.DefaultSerializer.given
import upickle.default.*
import upickle.implicits.key

import java.time.Instant

/** One action of the learner in the mailbox. Events refer to messages by ID and are saved under fixed `@key` tags. */
sealed trait MailboxEvent derives ReadWriter {
  def mailId: String

  def timestamp: Instant
}

/** Opening a message marks it read. */
@key("OpenMailEvent")
case class OpenMailEvent(mailId: String, timestamp: Instant) extends MailboxEvent derives ReadWriter

@key("MarkMailUnreadEvent")
case class MarkMailUnreadEvent(mailId: String, timestamp: Instant) extends MailboxEvent derives ReadWriter

/** Deleting is moving to [[MailFolder.TRASH]]; restoring is moving back to [[MailFolder.INBOX]]. */
@key("MoveMailEvent")
case class MoveMailEvent(mailId: String, movedTo: MailFolder, timestamp: Instant) extends MailboxEvent derives ReadWriter

/** The learner checked a link's real destination: the pointer or keyboard focus rested on it long enough to read
  * it, without clicking. `timestamp` is when the check started.
  */
@key("HoveredOverLinkInMailEvent")
case class HoveredOverLinkInMailEvent(mailId: String, hoveredDestination: String, timestamp: Instant)
  extends MailboxEvent derives ReadWriter

object HoveredOverLinkInMailEvent {
  /** How long a link must be pointed at or focused, without a click, before its destination counts as checked. */
  val checkMillis = 1000

  /** The check that pointing at `destination` in `mailId` at `at` continues: `pending` if it rests on the same link
    * (keeping the time the check started), else a new one starting now.
    */
  def pointingAt(pending: Option[HoveredOverLinkInMailEvent], mailId: String, destination: String, at: Instant): HoveredOverLinkInMailEvent =
    pending.filter(h => h.mailId == mailId && h.hoveredDestination == destination).getOrElse(HoveredOverLinkInMailEvent(mailId, destination, at))
}

/** Following a link is only simulated; the event records the real destination the learner chose. */
@key("ClickedOnLinkInMailEvent")
case class ClickedOnLinkInMailEvent(mailId: String, clickedDestination: String, timestamp: Instant)
  extends MailboxEvent derives ReadWriter

/** Opening an attachment is only simulated. */
@key("OpenedAttachmentEvent")
case class OpenedAttachmentEvent(mailId: String, attachment: String, timestamp: Instant)
  extends MailboxEvent derives ReadWriter

/** A locally sent message; it enters [[MailFolder.SENT]] read. There is no mail transport. */
@key("SendMailEvent")
case class SendMailEvent(mail: Mail, timestamp: Instant) extends MailboxEvent derives ReadWriter {
  def mailId: String = mail.id
}
