package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.AppLanguage.*
import munit.FunSuite
import upickle.default.*

class LanguageConfigSpec extends FunSuite {

  test("a workbook opens with its defaults, else the global default if offered, else its first language") {
    assertEquals(LanguageConfig(Seq(English, German), Some(German), Seq(SnapLanguage, Python, Java), Some(Java)).initialSelection,
      LanguageSelection(German, Java))
    assertEquals(LanguageConfig(Seq(German, English), availableProgrammingLanguages = Seq(SnapLanguage, Python)).initialSelection,
      LanguageSelection(English, Python))
    assertEquals(LanguageConfig(Seq(German), availableProgrammingLanguages = Seq(Java)).initialSelection, LanguageSelection(German, Java))
    assertEquals(LanguageConfig(Seq(French)).initialSelection, LanguageSelection(French, Python))
  }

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
}
