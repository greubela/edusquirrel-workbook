package it.evadid.workbook.content.wip

import it.evadid.core.util.io.TestFiles
import it.evadid.workbook.interactions.mailbox.MailText
import munit.FunSuite

class PhishingMailboxDataSpec extends FunSuite {
  test("each link mail links to its target, the w3Find table's expected answer, in every language of the workbook") {
    for language <- CreatePhishingWorkbook().languages.availableHumanLanguages do {
      val map = ujson.read(TestFiles.read(s"resources/languageMaps/eva/phishingMails/map-${language.localeCode}.json")).obj
        .map((key, value) => key.toLowerCase -> value)
      PhishingMailboxData.linkMails.zip(PhishingMailboxData.linkTargets).foreach((mail, target) =>
        mail.body match {
          case MailText.Entry(id) =>
            val body = map(id.entryKey).str
            assert(List(s"https://www.$target", s"https://$target").exists(link => body.contains(s"href=\"$link")),
              s"${language.name}: ${mail.id} does not link to $target")
          case MailText.Written(_) => fail(s"${mail.id}: its body is no language-map entry")
        })
    }
  }
}
