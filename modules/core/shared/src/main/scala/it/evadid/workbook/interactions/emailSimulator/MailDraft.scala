package it.evadid.workbook.interactions.emailSimulator

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** Why a draft cannot be sent; each reason names the label explaining it. */
enum MailDraftError(val label: LanguageMapContentId) {
  case InvalidRecipient extends MailDraftError(InteractionEditorLabel.MailEditor("InvalidRecipient"))
  case MissingSubject extends MailDraftError(InteractionEditorLabel.MailEditor("MissingSubject"))
  case MissingBody extends MailDraftError(InteractionEditorLabel.MailEditor("MissingBody"))
  case DuplicateId extends MailDraftError(InteractionEditorLabel.MailEditor("DuplicateId"))
}

case class MailDraft(to: String = "", subject: String = "", body: String = "", attachment: Option[String] = None) {
  def recipientList: Seq[String] = to.split("[,;]", -1).toList.map(_.trim)

  def validationError: Option[MailDraftError] = {
    val valid = recipientList.forall(r => r.matches("[^\\s@,;<>]+@[^\\s@,;<>]+\\.[^\\s@,;<>]+"))
    if (!valid) Some(MailDraftError.InvalidRecipient)
    else if (subject.trim.isEmpty) Some(MailDraftError.MissingSubject)
    else if (body.trim.isEmpty) Some(MailDraftError.MissingBody)
    else None
  }

  /** The plain-text message this draft becomes when `account` sends it; validate the draft first. */
  def toMail(id: String, account: String, displayedTime: String): Mail =
    Mail(id, account, account, subject.trim, body, attachment, displayedTime, MailFolder.SENT, recipients = recipientList)
}

object MailDraft {
  private def prefix(value: String, prefix: String): String =
    if (value.toLowerCase.startsWith(prefix.toLowerCase)) value else prefix + " " + value

  def reply(mail: Mail, plainBody: String): MailDraft =
    MailDraft(mail.sender, prefix(mail.subject, "Re:"), s"\n\n${mail.senderName} <${mail.sender}>:\n$plainBody")

  def forward(mail: Mail, plainBody: String): MailDraft =
    MailDraft("", prefix(mail.subject, "Fwd:"), s"\n\n${mail.senderName} <${mail.sender}>:\n$plainBody", mail.attachment)
}
