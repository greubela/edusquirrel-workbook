package it.evadid.core.datastructures.language.control

import munit.FunSuite
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMapContent, LanguageMapContentId, LanguageScope, LanguageSelection}
import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage, Python}
import it.evadid.core.datastructures.language.control.LanguageMapStorage
import it.evadid.core.datastructures.language.serialization.abstractions.{LanguageMapEntry, ParsedTriples}

class WorkbookContentStorageSpec extends FunSuite {
  private def entry(id: LanguageMapContentId, language: LanguageScope[HumanLanguage], text: String) =
    LanguageMapEntry(id, language, LanguageScope.AllLanguages, LanguageMapContent.plain(text))

  private def in(language: HumanLanguage) = LanguageSelection(language, Python)

  test("language-independent entries fill the languages without their own entry") {
    val id = LanguageMapContentId("test/fallback")
    val triples = ParsedTriples(Set(entry(id, LanguageScope.Only(English), "English text"), entry(id, LanguageScope.AllLanguages, "Universal text")))
    val map = LanguageMapStorage(triples, Set.empty).languageMaps(id)
    assertEquals(map.resolveText(in(English)), "English text")
    assertEquals(map.resolveText(in(German)), "Universal text")
  }

  test("a language-independent entry alone covers every language") {
    val id = LanguageMapContentId("test/universal")
    val map = LanguageMapStorage(ParsedTriples(Set(entry(id, LanguageScope.AllLanguages, "All languages"))), Set.empty).languageMaps(id)
    AppLanguage.humanLanguages.foreach(language => assertEquals(map.resolveText(in(language)), "All languages"))
  }
}
