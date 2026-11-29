package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.workbook.support.DesignDecision
import munit.FunSuite
import upickle.default.*

class LanguageConfigSpec extends FunSuite {

  test("a workbook opens with its default, else the current language if offered, else the global default, else its first".tag(DesignDecision)) {
    val englishPython = LanguageSelection(English, Python)
    val monks = LanguageConfig(Seq(English, German), Some(German), Seq(SnapLanguage, Python, Java), Some(Java))
    assertEquals(monks.selectionOpening(englishPython), LanguageSelection(German, Java))
    val plain = LanguageConfig(Seq(German, English), availableProgrammingLanguages = Seq(SnapLanguage, Python, Java))
    assertEquals(plain.selectionOpening(LanguageSelection(German, Java)), LanguageSelection(German, Java))
    assertEquals(plain.selectionOpening(LanguageSelection(French, C)), englishPython)
    assertEquals(LanguageConfig(Seq(German), availableProgrammingLanguages = Seq(Java)).selectionOpening(englishPython), LanguageSelection(German, Java))
    assertEquals(LanguageConfig(Seq(French)).selectionOpening(LanguageSelection(German, C)), LanguageSelection(French, C),
      "without programming languages the current one is kept")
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
