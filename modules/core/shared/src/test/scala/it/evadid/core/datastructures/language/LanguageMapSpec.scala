package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageScope.{AllLanguages, Only}
import it.evadid.workbook.support.DesignDecision
import munit.FunSuite
import upickle.default.*

class LanguageMapSpec extends FunSuite {
  private def text(value: String) = LanguageMapContent.plain(value)
  private def code(language: ProgrammingLanguage, value: String) = LanguageMapContent.Code(language, value)
  private def entry(human: LanguageScope[HumanLanguage], programming: LanguageScope[ProgrammingLanguage], content: LanguageMapContent) =
    LanguageMap.Entry[HumanAndProgrammingLanguage](CombinedLanguage(human, programming), content)

  test("a specific entry beats a language-independent one regardless of order") {
    val map = LanguageMap.universalMap[HumanLanguage]("everyone").withFallback(LanguageMap.mapBasedLanguageMap(Map(German -> "Deutsch")))
    assertEquals(map.getInLanguage(German), "Deutsch")
    assertEquals(map.getInLanguage(French), "everyone")
    assertEquals(map.availableLanguages, AppLanguage.humanLanguages)
  }

  test("missing translations stay absent and describe the available languages") {
    val map = LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(English -> "Hello"))
    assertEquals(map.contentIn(French).map(_.asString), None)
    assertEquals(map.getInLanguage(French), "[no French (available: English)]")
    assertEquals(LanguageMap.empty[HumanLanguage].availableLanguages, Nil)
  }

  test("the same text for every language is stored as one language-independent entry") {
    val map = LanguageMap.mapBasedLanguageMap[HumanLanguage](AppLanguage.humanLanguages.map(_ -> "same").toMap)
    assertEquals(map.entries, Seq(LanguageMap.Entry[HumanLanguage](AllLanguages, text("same"))))
  }

  test("concatenation keeps the shared languages and language independence") {
    val first = LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(English -> "one", German -> "eins"))
    val joined = LanguageMap.concatLanguageMaps(first, LanguageMap.universalMap[HumanLanguage]("!"))
    assertEquals(joined.availableLanguages, Seq(English, German))
    assertEquals(joined.getInLanguage(German), "eins!")
    val universal = LanguageMap.concatLanguageMaps(LanguageMap.universalMap[ProgrammingLanguage]("a"), LanguageMap.universalMap[ProgrammingLanguage]("b"))
    assertEquals(universal.entries.map(_.scope), Seq(AllLanguages))
    assertEquals(universal.getInLanguage(Java), "ab")
  }

  test("human resolution prefers the selected language, then English, then any content".tag(DesignDecision)) {
    val map = LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(English -> "Hello", German -> "Hallo"))
    assertEquals(map.resolveText(LanguageSelection(German, Python)), "Hallo")
    assertEquals(map.resolveText(LanguageSelection(French, Python)), "Hello")
    assertEquals(LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(Danish -> "Hej")).resolveText(LanguageSelection(French, Python)), "Hej")
  }

  test("code keeps the selected programming language before the selected human language".tag(DesignDecision)) {
    val map = LanguageMap[HumanAndProgrammingLanguage](Seq(
      entry(Only(English), Only(Java), code(Java, "// English")),
      entry(Only(German), Only(Python), code(Python, "# Deutsch"))))
    assertEquals(map.resolve(LanguageSelection(German, Java)), Some(code(Java, "// English")))
    assertEquals(map.resolve(LanguageSelection(German, Python)), Some(code(Python, "# Deutsch")))
    assertEquals(map.resolve(LanguageSelection(German, C)), Some(code(Python, "# Deutsch")))
  }

  test("language-independent code is used before another human language's code") {
    val map = LanguageMap[HumanAndProgrammingLanguage](Seq(
      entry(Only(English), Only(Java), code(Java, "// English comment")),
      entry(AllLanguages, Only(Java), code(Java, "// no comment"))))
    assertEquals(map.resolve(LanguageSelection(German, Java)), Some(code(Java, "// no comment")))
    assertEquals(map.resolve(LanguageSelection(English, Java)), Some(code(Java, "// English comment")))
  }

  test("text applies to every programming language and projects back to human languages") {
    val human = LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(English -> "Hello", German -> "Hallo"))
    val combined = human.forEverySecond[ProgrammingLanguage]
    assertEquals(combined.resolveText(LanguageSelection(German, SQL)), "Hallo")
    assertEquals(combined.withSecond(Java).getInLanguage(German), "Hallo")
    val specific = LanguageMap(entry(Only(German), Only(Java), text("Java-Text")) +: combined.entries)
    assertEquals(specific.withSecond(Java).getInLanguage(German), "Java-Text")
    assertEquals(specific.withSecond(Python).getInLanguage(German), "Hallo")
  }

  test("maps are saved as scoped entries in the authored vocabulary") {
    val map = LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(German -> "Hallo"))
      .withFallback(LanguageMap[HumanLanguage](Seq(LanguageMap.Entry[HumanLanguage](AllLanguages, LanguageMapContent.Text("**x**", LanguageMapContent.TextFormat.Markdown)))))
    assertEquals(ujson.read(write(map)), ujson.read("""[["German","Hallo"],["AllLanguages",{"markdown":"**x**"}]]"""))
    assertEquals(read[LanguageMap[HumanLanguage]](write(map)), map)
    val combined = LanguageMap[HumanAndProgrammingLanguage](Seq(entry(AllLanguages, Only(Java), code(Java, "x"))))
    assertEquals(ujson.read(write(combined)), ujson.read("""[[["AllLanguages","Java"],{"code":{"Java":"x"}}]]"""))
    assertEquals(read[LanguageMap[HumanAndProgrammingLanguage]](write(combined)), combined)
  }
}
