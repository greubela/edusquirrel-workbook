package it.evadid.workbook.content.wip

import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.elements.display.MailPreview
import it.evadid.workbook.interactions.mailbox.{Mail, MailFolder, MailText, MailboxInteraction}

/** Grandpa Jürgen's mails, transcribed from the original's `E-Mail-Simulation/skripts/mails.py` and maintained here
  * since their texts were translated, and those of [[linkMails]]. The sender's name, subject and body of each lie in the
  * language map `phishingMails` ([[authored]]).
  */
object PhishingMailboxData {
  /** Grandpa Jürgen's account, the addressee of every example. */
  val account = "opa.jürgen@gmail.com"
  /** The examples' local images, relative to the workbook resources. */
  val imageDirectory = "phishing/Arbeitsheft_Phishing/E-Mail-Simulation/"
  /** The sorting exercise's mails, each with the folder it belongs in. */
  val mails: Seq[Mail] = List(
    example(1, "angebote@check25.net", "23.06.2026 13:12", MailFolder.TRASH),
    example(2, "schnurzilla@gmail.com", "20.06.2026 15:42", MailFolder.MARKED),
    example(3, "lotto@gewinn.ior", "17.06.2026 14:32", MailFolder.TRASH),
    example(4, "klarna@zahl-erinnerung.net", "23.06.26, 12:00", MailFolder.TRASH),
    example(5, "info@infos.joyn.de", "24.06.26, 12:00", MailFolder.ARCHIVE),
    example(6, "post.b@nk.to", "23.06.26, 12:10", MailFolder.TRASH),
    example(7, "info@medimarkl.com", "22.06.26, 16:17", MailFolder.TRASH),
    example(8, "sonnenblume123@web.de", "17.06.2026 16:41", MailFolder.MARKED),
    example(9, "Deutsche-Telekom@hawai.kr", "24.06.2026 17:24", MailFolder.TRASH),
    example(10, "no-reply@toogoodtogo.com", "15.06.2026 08:12", MailFolder.MARKED),
    example(11, "sg_tt_berlin@info-tischtennis.net", "17.06.2026 14:14", MailFolder.TRASH, Some("Anmeldefomular.pdf.exe")),
    example(12, "noreply-de@info.riverty.com", "25.06.2026 11:14", MailFolder.MARKED),
    example(13, "service@deutschestheater.de", "17.06.2026 12:51", MailFolder.ARCHIVE),
    example(14, "peter.sänger@stiftung-naturschutz.de", "13.06.2026 11:36", MailFolder.MARKED),
    example(15, "netflix@suppor.de", "26.06.2026 13:36", MailFolder.TRASH)
  )

  /** The sorting exercise of the examples; `allowCompose` adds writing practice. */
  def mailbox(elementId: ElementId, allowCompose: Boolean = false): MailboxInteraction =
    MailboxInteraction(elementId, mails, account, allowCompose, Some(imageDirectory))

  /** `mail` of this account, shown alone. */
  def preview(elementId: ElementId, mail: Mail): MailPreview = MailPreview(elementId, mail, account, Some(imageDirectory))

  /** The mails of "Warnzeichen 3" whose hidden links its table asks for, one per row; written for this edition, since
    * the original's accompanying material is missing.
    */
  val linkMails: Seq[Mail] = List(
    authored("w3-link-1", "kurse@lernportal-online.de", "02.06.2026 16:12"),
    authored("w3-link-2", "deals@shop-angebote24.net", "03.06.2026 09:47"),
    authored("w3-link-3", "karin.mueller@web.de", "04.06.2026 19:30")
  )

  /** Where the link of each of [[linkMails]] leads, in order, without protocol: the table's expected answers, which
    * every language's mail body links to (PhishingMailboxDataSpec). */
  val linkTargets: Seq[String] = List("freecodecamp.org/learn", "verbraucherzentrale.de/wissen/digitale-welt/phishingradar", "ecosia.org")

  /** An empty mailbox of the same account for local writing practice. */
  def practiceMailbox(elementId: ElementId): MailboxInteraction = MailboxInteraction(elementId, Nil, account, allowCompose = true)

  /** One of the sorting exercise's examples, addressed to [[account]]: `phishing-<two-digit number>`. */
  private def example(number: Int, sender: String, timestamp: String, folder: MailFolder, attachment: Option[String] = None): Mail =
    authored(f"phishing-$number%02d", sender, timestamp, Some(folder), attachment, List(account))

  /** A mail of this edition whose sender's name, subject and body are the entries `<id without dashes>SenderName`,
    * `…Subject` and `…Body` of the language map `phishingMails`, its body HTML.
    */
  private def authored(id: String, sender: String, timestamp: String, expectedFolder: Option[MailFolder] = None,
      attachment: Option[String] = None, recipients: Seq[String] = Nil): Mail = {
    def entry(part: String) = MailText.Entry(LanguageMapContentId("phishingMails", id.replace("-", "") + part))

    Mail(id, sender, entry("SenderName"), entry("Subject"), entry("Body"), attachment, timestamp,
      expectedFolder = expectedFolder, bodyHtml = true, recipients = recipients)
  }
}
