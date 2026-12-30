package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageScope.{AllLanguages, Only}
import it.evadid.core.datastructures.language.serialization.abstractions.{LanguageMapEntry, ParsedTriples}
import munit.FunSuite

class TranslationCoverageSpec extends FunSuite {
  private def entries(area: String, scope: LanguageScope[HumanLanguage], keys: Seq[String]) =
    keys.map(key => LanguageMapEntry(LanguageMapContentId(area, key), scope, LanguageScope.AllLanguages, LanguageMapContent.plain(key)))

  private val keys = (1 to 20).map(number => s"text$number")
  private val triples = ParsedTriples((
    entries("basic", Only(English), keys) ++
      entries("basic", Only(German), keys) ++
      entries("basic", Only(Danish), keys.drop(1)) ++
      entries("basic", Only(French), keys.take(10) :+ "onlyFrench") ++
      entries("basic", AllLanguages, Seq("logo")) ++
      entries("otherWorkbook", Only(English), keys) ++
      entries("otherWorkbook", Only(Spanish), keys)
    ).toSet)

  test("a language's coverage counts its texts of the reference language's keys in the chosen areas") {
    val coverage = TranslationCoverage.of(triples, Set("basic"))
    assertEquals(coverage(German), TranslationCoverage(20, 20))
    assertEquals(coverage(French), TranslationCoverage(10, 20))
    assertEquals(coverage(French).percent, 50)
    assertEquals(coverage(Spanish), TranslationCoverage(0, 20))
    assertEquals(AppLanguage.humanLanguages.map(language => language -> coverage(language).status).toMap, Map[HumanLanguage, TranslationStatus](
      English -> TranslationStatus.Complete, German -> TranslationStatus.Complete, Danish -> TranslationStatus.Complete,
      French -> TranslationStatus.Partial, Spanish -> TranslationStatus.Unsupported, Turkish -> TranslationStatus.Unsupported,
      Ukrainian -> TranslationStatus.Unsupported, Russian -> TranslationStatus.Unsupported))
    assertEquals(TranslationCoverage.of(triples, Set("basic", "otherWorkbook"))(Spanish).status, TranslationStatus.Partial)
  }

  test("without reference texts every language counts as complete") {
    assertEquals(TranslationCoverage.of(ParsedTriples.empty, Set("basic")).values.map(_.status).toSet, Set(TranslationStatus.Complete))
  }
}
