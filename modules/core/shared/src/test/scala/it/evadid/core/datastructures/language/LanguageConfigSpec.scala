package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.AppLanguage.*
import munit.FunSuite
import upickle.default.*

class LanguageConfigSpec extends FunSuite {

  test("defaults must be offered") {
    intercept[IllegalArgumentException](LanguageConfig(Seq(English), Some(German)))
    intercept[IllegalArgumentException](LanguageConfig(Seq(English), defaultProgrammingLanguage = Some(Java)))
    intercept[IllegalArgumentException](LanguageConfig(Nil))
  }

  test("only workbooks with programming languages write them") {
    assertEquals(ujson.read(write(LanguageConfig(Seq(English)))), ujson.read("""{"availableHumanLanguages": ["English"]}"""))
    assertEquals(read[LanguageConfig]("""{"availableHumanLanguages": ["German"]}"""), LanguageConfig(Seq(German)))
    val programming = LanguageConfig(Seq(German), Some(German), Seq(Python, Java), Some(Java))
    assertEquals(read[LanguageConfig](write(programming)), programming)
  }

  test("a workbook opens in the user's preferred languages where it offers them, else as before") {
    val config = LanguageConfig(Seq(English, German), Some(English), Seq(Python, Java), Some(Python))
    val current = LanguageSelection(French, SnapLanguage)
    assertEquals(config.selectionOpening(current, Some(German), Some(Java)), LanguageSelection(German, Java))
    assertEquals(config.selectionOpening(current, Some(Spanish), Some(SnapLanguage)), LanguageSelection(English, Python),
      "a preference the workbook does not offer leaves its defaults")
    assertEquals(LanguageConfig(Seq(English)).selectionOpening(current, Some(German), Some(Java)), LanguageSelection(English, SnapLanguage),
      "without programming languages, the current one stays")
  }
}
