package it.evadid.workbook.interactions.emailSimulator

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionEditorLabel
import upickle.default.*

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
enum MailFolder(val persistedName: String, val label: LanguageMapContentId) {
  case INBOX extends MailFolder("inbox", InteractionEditorLabel.MailEditor("FolderInbox"))
  case SENT extends MailFolder("sent", InteractionEditorLabel.MailEditor("FolderSent"))
  case MARKED extends MailFolder("marked", InteractionEditorLabel.MailEditor("FolderMarked"))
  case ARCHIVE extends MailFolder("archive", InteractionEditorLabel.MailEditor("FolderArchive"))
  case TRASH extends MailFolder("trash", InteractionEditorLabel.MailEditor("FolderTrash"))
}

object MailFolder {
  /** Folders a learner sorts exercise messages into, and hence the only valid expected folders. */
  val sortingTargets: Seq[MailFolder] = values.toSeq.filterNot(Set(INBOX, SENT))

  def fromPersistedName(name: String): MailFolder =
    values.find(_.persistedName == name).getOrElse(throw new IllegalArgumentException(s"Unknown mail folder '$name'"))

  given ReadWriter[MailFolder] = readwriter[String].bimap(_.persistedName, fromPersistedName)
}
