package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.core.datastructures.language.AppLanguage

class LanguageSelectionLineSpec extends munit.FunSuite {
  test("every human language can be offered in the picker") {
    assertEquals(AppLanguage.humanLanguages.filterNot(LanguageSelectionLine.flag.contains), Seq.empty)
  }
}
