package it.evadid.workbook.interactions.mailbox

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionEditorLabel
import upickle.default.*
import upickle.implicits.key

/** An immutable message. Where it lies and whether it was read follow from the [[MailboxEvent]]s of a
  * [[MailboxState]]; `initialFolder` is its placement before any event and `expectedFolder` the exercise answer.
  * `timestamp` is the date the message displays: fictional teaching data, intentionally text rather than an
  * `Instant`, since it is no point in time of the learner's interaction.
  */
case class Mail(id: String, sender: String, senderName: String, subject: String, body: String,
    attachment: Option[String], timestamp: String, initialFolder: MailFolder = MailFolder.INBOX,
    expectedFolder: Option[MailFolder] = None, bodyHtml: Boolean = false,
    recipients: Seq[String] = Nil) derives ReadWriter

/** Folders are exclusive. MARKED holds genuine messages requiring action, as in the original phishing simulator. */
enum MailFolder(val label: LanguageMapContentId) derives ReadWriter {
  @key("inbox") case INBOX extends MailFolder(InteractionEditorLabel.MailEditor("FolderInbox"))
  @key("sent") case SENT extends MailFolder(InteractionEditorLabel.MailEditor("FolderSent"))
  @key("marked") case MARKED extends MailFolder(InteractionEditorLabel.MailEditor("FolderMarked"))
  @key("archive") case ARCHIVE extends MailFolder(InteractionEditorLabel.MailEditor("FolderArchive"))
  @key("trash") case TRASH extends MailFolder(InteractionEditorLabel.MailEditor("FolderTrash"))
}

object MailFolder {
  /** Folders a learner sorts exercise messages into, and hence the only valid expected folders. */
  val sortingTargets: Seq[MailFolder] = values.toSeq.filterNot(Set(INBOX, SENT))
}
