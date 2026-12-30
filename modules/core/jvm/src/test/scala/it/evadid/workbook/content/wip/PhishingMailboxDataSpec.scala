package it.evadid.workbook.content.wip

import it.evadid.core.util.io.TestFiles
import munit.FunSuite

class PhishingMailboxDataSpec extends FunSuite {
  test("each link mail links to its target, the w3Find table's expected answer, in every language") {
    assertEquals(PhishingMailboxData.linkTargets.size, PhishingMailboxData.linkMails.size)
    for language <- List("de", "en", "dk") do {
      val map = ujson.read(TestFiles.read(s"resources/languageMaps/eva/phishingMails/map-$language.json")).obj
      PhishingMailboxData.linkTargets.zipWithIndex.foreach((target, index) =>
        val body = map(s"w3Link${index + 1}Body").str
        assert(List(s"https://www.$target", s"https://$target").exists(link => body.contains(s"href=\"$link")),
          s"$language: mail ${index + 1} does not link to $target"))
    }
  }
}
