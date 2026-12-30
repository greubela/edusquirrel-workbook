package it.evadid.workbook.content.wip

import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.elements.display.MailPreview
import it.evadid.workbook.interactions.mailbox.{Mail, MailboxInteraction}

/** Grandpa Jürgen's mails, read from the original workbook assets by tools/dev/import-phishing-mails.py, and those of
  * [[linkMails]]. The sender's name, subject and body of each lie in the language map `phishingMails`, as
  * `<mail id in camel case>Subject` and so on.
  */
object PhishingMailboxData {
  /** Grandpa Jürgen's account, the addressee of every example. */
  val account = "opa.jürgen@gmail.com"
  /** The examples' local images, relative to the workbook resources. */
  val imageDirectory = "phishing/Arbeitsheft_Phishing/E-Mail-Simulation/"
  lazy val mails: Seq[Mail] = JsonText.read[Seq[Mail]](data)

  /** The sorting exercise of the examples; `allowCompose` adds writing practice. */
  def mailbox(elementId: ElementId, allowCompose: Boolean = false): MailboxInteraction =
    MailboxInteraction(elementId, mails, account, allowCompose, Some(imageDirectory))

  /** `mail` of this account, shown alone. */
  def preview(elementId: ElementId, mail: Mail): MailPreview = MailPreview(elementId, mail, account, Some(imageDirectory))

  /** The mails of "Warnzeichen 3" whose hidden links its table asks for, one per row; written for this edition, since
    * the original's accompanying material is missing.
    */
  lazy val linkMails: Seq[Mail] = JsonText.read[Seq[Mail]](linkData)

  /** Where the link of each of [[linkMails]] leads, in order, without protocol: the table's expected answers, which
    * every language's mail body links to (PhishingMailboxDataSpec). */
  val linkTargets: Seq[String] = List("freecodecamp.org/learn", "verbraucherzentrale.de/wissen/digitale-welt/phishingradar", "ecosia.org")

  /** An empty mailbox of the same account for local writing practice. */
  def practiceMailbox(elementId: ElementId): MailboxInteraction = MailboxInteraction(elementId, Nil, account, allowCompose = true)

  private val data =
    """[
  {
    "id": "phishing-01",
    "sender": "angebote@check25.net",
    "senderName": {
      "entry": "phishingMails/phishing01SenderName"
    },
    "subject": {
      "entry": "phishingMails/phishing01Subject"
    },
    "body": {
      "entry": "phishingMails/phishing01Body"
    },
    "expectedFolder": "trash",
    "attachment": null,
    "timestamp": "23.06.2026 13:12",
    "bodyHtml": true,
    "recipients": [
      "opa.jürgen@gmail.com"
    ]
  },
  {
    "id": "phishing-02",
    "sender": "schnurzilla@gmail.com",
    "senderName": {
      "entry": "phishingMails/phishing02SenderName"
    },
    "subject": {
      "entry": "phishingMails/phishing02Subject"
    },
    "body": {
      "entry": "phishingMails/phishing02Body"
    },
    "expectedFolder": "marked",
    "attachment": null,
    "timestamp": "20.06.2026 15:42",
    "bodyHtml": true,
    "recipients": [
      "opa.jürgen@gmail.com"
    ]
  },
  {
    "id": "phishing-03",
    "sender": "lotto@gewinn.ior",
    "senderName": {
      "entry": "phishingMails/phishing03SenderName"
    },
    "subject": {
      "entry": "phishingMails/phishing03Subject"
    },
    "body": {
      "entry": "phishingMails/phishing03Body"
    },
    "expectedFolder": "trash",
    "attachment": null,
    "timestamp": "17.06.2026 14:32",
    "bodyHtml": true,
    "recipients": [
      "opa.jürgen@gmail.com"
    ]
  },
  {
    "id": "phishing-04",
    "sender": "klarna@zahl-erinnerung.net",
    "senderName": {
      "entry": "phishingMails/phishing04SenderName"
    },
    "subject": {
      "entry": "phishingMails/phishing04Subject"
    },
    "body": {
      "entry": "phishingMails/phishing04Body"
    },
    "expectedFolder": "trash",
    "attachment": null,
    "timestamp": "23.06.26, 12:00",
    "bodyHtml": true,
    "recipients": [
      "opa.jürgen@gmail.com"
    ]
  },
  {
    "id": "phishing-05",
    "sender": "info@infos.joyn.de",
    "senderName": {
      "entry": "phishingMails/phishing05SenderName"
    },
    "subject": {
      "entry": "phishingMails/phishing05Subject"
    },
    "body": {
      "entry": "phishingMails/phishing05Body"
    },
    "expectedFolder": "archive",
    "attachment": null,
    "timestamp": "24.06.26, 12:00",
    "bodyHtml": true,
    "recipients": [
      "opa.jürgen@gmail.com"
    ]
  },
  {
    "id": "phishing-06",
    "sender": "post.b@nk.to",
    "senderName": {
      "entry": "phishingMails/phishing06SenderName"
    },
    "subject": {
      "entry": "phishingMails/phishing06Subject"
    },
    "body": {
      "entry": "phishingMails/phishing06Body"
    },
    "expectedFolder": "trash",
    "attachment": null,
    "timestamp": "23.06.26, 12:10",
    "bodyHtml": true,
    "recipients": [
      "opa.jürgen@gmail.com"
    ]
  },
  {
    "id": "phishing-07",
    "sender": "info@medimarkl.com",
    "senderName": {
      "entry": "phishingMails/phishing07SenderName"
    },
    "subject": {
      "entry": "phishingMails/phishing07Subject"
    },
    "body": {
      "entry": "phishingMails/phishing07Body"
    },
    "expectedFolder": "trash",
    "attachment": null,
    "timestamp": "22.06.26, 16:17",
    "bodyHtml": true,
    "recipients": [
      "opa.jürgen@gmail.com"
    ]
  },
  {
    "id": "phishing-08",
    "sender": "sonnenblume123@web.de",
    "senderName": {
      "entry": "phishingMails/phishing08SenderName"
    },
    "subject": {
      "entry": "phishingMails/phishing08Subject"
    },
    "body": {
      "entry": "phishingMails/phishing08Body"
    },
    "expectedFolder": "marked",
    "attachment": null,
    "timestamp": "17.06.2026 16:41",
    "bodyHtml": true,
    "recipients": [
      "opa.jürgen@gmail.com"
    ]
  },
  {
    "id": "phishing-09",
    "sender": "Deutsche-Telekom@hawai.kr",
    "senderName": {
      "entry": "phishingMails/phishing09SenderName"
    },
    "subject": {
      "entry": "phishingMails/phishing09Subject"
    },
    "body": {
      "entry": "phishingMails/phishing09Body"
    },
    "expectedFolder": "trash",
    "attachment": null,
    "timestamp": "24.06.2026 17:24",
    "bodyHtml": true,
    "recipients": [
      "opa.jürgen@gmail.com"
    ]
  },
  {
    "id": "phishing-10",
    "sender": "no-reply@toogoodtogo.com",
    "senderName": {
      "entry": "phishingMails/phishing10SenderName"
    },
    "subject": {
      "entry": "phishingMails/phishing10Subject"
    },
    "body": {
      "entry": "phishingMails/phishing10Body"
    },
    "expectedFolder": "marked",
    "attachment": null,
    "timestamp": "15.06.2026 08:12",
    "bodyHtml": true,
    "recipients": [
      "opa.jürgen@gmail.com"
    ]
  },
  {
    "id": "phishing-11",
    "sender": "sg_tt_berlin@info-tischtennis.net",
    "senderName": {
      "entry": "phishingMails/phishing11SenderName"
    },
    "subject": {
      "entry": "phishingMails/phishing11Subject"
    },
    "body": {
      "entry": "phishingMails/phishing11Body"
    },
    "expectedFolder": "trash",
    "attachment": "Anmeldefomular.pdf.exe",
    "timestamp": "17.06.2026 14:14",
    "bodyHtml": true,
    "recipients": [
      "opa.jürgen@gmail.com"
    ]
  },
  {
    "id": "phishing-12",
    "sender": "noreply-de@info.riverty.com",
    "senderName": {
      "entry": "phishingMails/phishing12SenderName"
    },
    "subject": {
      "entry": "phishingMails/phishing12Subject"
    },
    "body": {
      "entry": "phishingMails/phishing12Body"
    },
    "expectedFolder": "marked",
    "attachment": null,
    "timestamp": "25.06.2026 11:14",
    "bodyHtml": true,
    "recipients": [
      "opa.jürgen@gmail.com"
    ]
  },
  {
    "id": "phishing-13",
    "sender": "service@deutschestheater.de",
    "senderName": {
      "entry": "phishingMails/phishing13SenderName"
    },
    "subject": {
      "entry": "phishingMails/phishing13Subject"
    },
    "body": {
      "entry": "phishingMails/phishing13Body"
    },
    "expectedFolder": "archive",
    "attachment": null,
    "timestamp": "17.06.2026 12:51",
    "bodyHtml": true,
    "recipients": [
      "opa.jürgen@gmail.com"
    ]
  },
  {
    "id": "phishing-14",
    "sender": "peter.sänger@stiftung-naturschutz.de",
    "senderName": {
      "entry": "phishingMails/phishing14SenderName"
    },
    "subject": {
      "entry": "phishingMails/phishing14Subject"
    },
    "body": {
      "entry": "phishingMails/phishing14Body"
    },
    "expectedFolder": "marked",
    "attachment": null,
    "timestamp": "13.06.2026 11:36",
    "bodyHtml": true,
    "recipients": [
      "opa.jürgen@gmail.com"
    ]
  },
  {
    "id": "phishing-15",
    "sender": "netflix@suppor.de",
    "senderName": {
      "entry": "phishingMails/phishing15SenderName"
    },
    "subject": {
      "entry": "phishingMails/phishing15Subject"
    },
    "body": {
      "entry": "phishingMails/phishing15Body"
    },
    "expectedFolder": "trash",
    "attachment": null,
    "timestamp": "26.06.2026 13:36",
    "bodyHtml": true,
    "recipients": [
      "opa.jürgen@gmail.com"
    ]
  }
]"""

  private val linkData =
    """[
  {
    "id": "w3-link-1",
    "sender": "kurse@lernportal-online.de",
    "senderName": {
      "entry": "phishingMails/w3Link1SenderName"
    },
    "subject": {
      "entry": "phishingMails/w3Link1Subject"
    },
    "body": {
      "entry": "phishingMails/w3Link1Body"
    },
    "attachment": null,
    "timestamp": "02.06.2026 16:12",
    "bodyHtml": true
  },
  {
    "id": "w3-link-2",
    "sender": "deals@shop-angebote24.net",
    "senderName": {
      "entry": "phishingMails/w3Link2SenderName"
    },
    "subject": {
      "entry": "phishingMails/w3Link2Subject"
    },
    "body": {
      "entry": "phishingMails/w3Link2Body"
    },
    "attachment": null,
    "timestamp": "03.06.2026 09:47",
    "bodyHtml": true
  },
  {
    "id": "w3-link-3",
    "sender": "karin.mueller@web.de",
    "senderName": {
      "entry": "phishingMails/w3Link3SenderName"
    },
    "subject": {
      "entry": "phishingMails/w3Link3Subject"
    },
    "body": {
      "entry": "phishingMails/w3Link3Body"
    },
    "attachment": null,
    "timestamp": "04.06.2026 19:30",
    "bodyHtml": true
  }
]"""
}
