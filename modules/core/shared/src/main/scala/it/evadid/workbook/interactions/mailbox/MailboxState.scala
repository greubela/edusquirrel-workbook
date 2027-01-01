package it.evadid.workbook.interactions.mailbox

import it.evadid.core.util.io.serializer.DefaultSerializer.canonicalSet
import upickle.default.*

/** A link of a mail by the real destination it leads to. */
case class MailLink(mailId: String, destination: String) derives ReadWriter

object MailLink {
  /** How long a link must be pointed at or focused, without a click, before its destination counts as checked. */
  val checkMillis = 1000
}

/** A link the learner followed (which is only simulated) and whether they had checked its destination before. */
case class LinkClick(link: MailLink, checked: Boolean) derives ReadWriter

/** The saved answer of a mailbox: what the learner did in it as facts, not as actions with times, which the history
  * keeps. Undoing something (moving a mail back, marking it unread again) gives the earlier answer. The mails are the
  * task's; with them the answer is a [[Mailbox]], which makes every change.
  *
  * Without default values, so that an answer saved otherwise fails to read instead of reading as empty.
  *
  * @param movedTo           the folder of each mail that lies elsewhere than in its initial folder
  * @param read              the mails that are read now
  * @param sent              the mails sent locally, in sending order
  * @param checkedLinks      the links whose destination was pointed at or focused long enough to read it ([[MailLink.checkMillis]])
  * @param openedAttachments the mails whose attachment was opened (which is only simulated)
  */
case class MailboxState(movedTo: Map[String, MailFolder], read: Set[String], sent: Seq[Mail], checkedLinks: Set[MailLink],
    linkClicks: Set[LinkClick], openedAttachments: Set[String]) {

  /** The links followed while their destination was not checked; the phishing risk the exercises teach to avoid. */
  def uncheckedLinks: Set[MailLink] = linkClicks.filterNot(_.checked).map(_.link)
}

object MailboxState {
  /** The untouched mailbox of `mails`: only mails that start as sent are read. */
  def initial(mails: Seq[Mail]): MailboxState =
    MailboxState(Map.empty, mails.filter(_.initialFolder == MailFolder.SENT).map(_.id).toSet, Nil, Set.empty, Set.empty, Set.empty)

  private given mailIds: ReadWriter[Set[String]] = canonicalSet(readwriter[String])

  private given mailLinks: ReadWriter[Set[MailLink]] = canonicalSet(readwriter[MailLink])

  private given linkClicks: ReadWriter[Set[LinkClick]] = canonicalSet(readwriter[LinkClick])

  given ReadWriter[MailboxState] = macroRW
}
