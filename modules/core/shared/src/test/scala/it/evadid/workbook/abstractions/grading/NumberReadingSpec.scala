package it.evadid.workbook.abstractions.grading

import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContent}
import it.evadid.core.datastructures.language.LanguageMapContent.TextFormat
import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.core.datastructures.number.ReadNumber
import it.evadid.core.datastructures.state.State
import it.evadid.workbook.support.TestLanguageMaps
import munit.FunSuite

class NumberReadingSpec extends FunSuite {
  private val entries = Map(
    "NumberReading-ReadAs" -> ("gelesen als: _", "read as: _"),
    "NumberReading-Approximately" -> ("ca. _", "approx. _"),
    "NumberReading-AtLeast" -> ("mindestens _", "at least _"),
    "NumberReading-DecimalMark" -> (",", "."),
    "NumberReading-UnitTonne" -> ("Tonnen", "tonnes"),
    "NumberReading-UnitWattHour" -> ("Wattstunden", "watt hours"),
    "NumberReading-PrefixKilo" -> ("Kilo", "kilo"))

  private def reading(language: HumanLanguage, typed: String) = {
    val texts = TestLanguageMaps.texts(State(language))(id => entries.get(id.entryKey).orElse(entries.collectFirst { case (key, value) if key.toLowerCase == id.entryKey => value }).map((de, en) =>
      LanguageMap.tabulate[HumanLanguage](Map(German -> LanguageMapContent.Text(de, TextFormat.Template),
        English -> LanguageMapContent.Text(en, TextFormat.Template)))))
    ReadNumber.parse(typed).flatMap(read => texts.now().map(NumberReading.text(read, _)))
  }

  test("a read number is shown with the language's decimal mark and unit names, grouped by narrow spaces as it is read back") {
    assertEquals(reading(German, "~100 500.5t"), Some("gelesen als: ca. 100\u202f500,5 Tonnen"))
    assertEquals(reading(English, "~100 500.5t"), Some("read as: approx. 100\u202f500.5 tonnes"))
    assertEquals(reading(German, "820 kWh"), Some("gelesen als: 820 Kilowattstunden"))
    assertEquals(reading(German, "-1234"), Some("gelesen als: -1\u202f234"))
    assertEquals(reading(English, ">= 3 Äpfel"), Some("read as: at least 3 Äpfel"), "a word of the learner's stays as written")
    assertEquals(ReadNumber.parse("65\u202f536").map(_.value), Some(BigDecimal(65536)), "a shown number reads the same")
  }

  test("nothing is shown for text that is no number") {
    assertEquals(reading(German, "viel"), None)
  }
}
