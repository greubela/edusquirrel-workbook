package it.evadid.workbook.interactions.mailbox

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionEditorLabel
import upickle.default.*
import upickle.implicits.key

/** An immutable message. Where it lies and whether it was read follow from the [[MailboxEvent]]s of a
  * [[MailboxState]]; `initialFolder` is its placement before any event and `expectedFolder` the exercise answer.
  * `timestamp` is the date the message displays: fictional teaching data, intentionally text rather than an
  * `Instant`, since it is no point in time of the learner's interaction. The sender's name, the subject and the body
  * are [[MailText]]s, read in the page's language; the sender's address, the date and link targets stay as written,
  * since learners check exactly those.
  */
case class Mail(id: String, sender: String, senderName: MailText, subject: MailText, body: MailText,
    attachment: Option[String], timestamp: String, initialFolder: MailFolder = MailFolder.INBOX,
    expectedFolder: Option[MailFolder] = None, bodyHtml: Boolean = false,
    recipients: Seq[String] = Nil) derives ReadWriter {
  /** The texts this mail shows where `entry` reads a language-map entry. */
  def textsWith(entry: LanguageMapContentId => String): MailTexts = {
    def shown(text: MailText): String = text match {
      case MailText.Entry(id) => entry(id)
      case MailText.Written(written) => written
    }
    MailTexts(shown(senderName), shown(subject), shown(body))
  }
}

/** A text of a mail: an authored mail's language-map entry ([[MailText.Entry]]), or what a learner wrote
  * ([[MailText.Written]]). Written text is saved as a plain string, so states that hold mails as plain strings load
  * with their texts as written.
  */
enum MailText {
  case Entry(id: LanguageMapContentId)
  case Written(text: String)
}

object MailText {
  given ReadWriter[MailText] = readwriter[ujson.Value].bimap[MailText](
    {
      case Entry(id) => ujson.Obj("entry" -> id.fullId)
      case Written(text) => ujson.Str(text)
    },
    {
      case ujson.Str(text) => Written(text)
      case json => Entry(LanguageMapContentId(json("entry").str))
    })
}

/** A mail's texts as the page shows them ([[MailText]]), e.g. for quoting it in a reply. */
final case class MailTexts(senderName: String, subject: String, body: String)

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
